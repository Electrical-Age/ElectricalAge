# Persistence

Where Electrical Age (EA) state is saved, the NBT layout of nodes, the load/save lifecycle, save upgrades and the
ids that old worlds depend on. All of it is server side; clients get state only through publish packets
(see networking-gui.md).

## Where state lives

| State | Stored in | Written by |
|---|---|---|
| Nodes (six, transparent, voxel), element state, sim parts, inventories | `<world>/data/electricalAgeWorld<dim>.dat` key `nodes` | `server/ElnWorldSaves`, `node/NodeManager` |
| Ghost blocks (multiblock parts) | same file, key `ghost` | `ghost/GhostManager` |
| Save-wide config (`heatFurnaceFuel`, `electricalLampAging`, `batteryAging`, `infinitPortableBattery`, `reGenOre`, `cableRsFactor_lastUsed`) | same file, key `config`, dim 0 only | `server/SaveConfig` |
| Wind (`windHit`, `windTarget`, `windVariation`, `windTargetFiltred`) | same file, key `wind`, dim 0 only | `misc/WindProcess` |
| Robot Rails | vanilla SavedData `eln:robot_rails` (codec keys `rails`: each `pos`, `mount` (a direction's 3D data value, -1 none), `arms` (six bits by the same), `station`; `robots`: the cells each robot claims, by its entity's UUID). A copy of the blocks: a loaded chunk's blocks win over it | `robotics/rail/RailGraphData` |
| Trailers' beds | vanilla SavedData `eln:beds` (codec keys `beds`: each its `plot` number, its trailer's UUID `id`, its `pose`, its `owner`; `next`: the next plot to give out). The load is the blocks of that plot, in the same level's region files and node files | `bed/Beds` |
| Trailers | the entity `eln:quad_bike_trailer`: `standing` (on its legs), `bike` (the UUID of the one it is hitched to), `plot` (as in `eln:beds`, in case a crash loses the bed's entry there; taken back only if `plot_of`, the trailer's UUID, and `plot_in`, the level, still match), `colors`, `owner` | `trailer/Trailer` |
| Robots | the entity `eln:robot_bogie`: `driver` (`RobotDriver.CODEC`: its motion, what it still has to do), `clock`, `owner`, `commands` (`address`, `last_seq`, `last_result`, `fault`; `from`, `seq`, `op` of the request under way). `modules`: a list of `at` (three ints, the robot facing north), `type` (`frame`, `crate`, `mast`, `saw`), `facing`, a crate's `Items`; `job` (`SawJob.CODEC`: where it cut, for whom, and what is left to take down, `todo`; without that it looks the tree over again), `job_ended`. Results and commands are saved by `Protocol`'s numbers | `robotics/bogie/RobotBogie` |
| Robot Pendant | the stack's `minecraft:custom_data`: `robot` (UUID), `name`, `place` | `robotics/bogie/RobotPendantItem` |
| Oil & water reservoirs | vanilla SavedData `eln:reservoirs` (codec keys `next_id`, `reservoirs`, `keys`); `eln:oil_reservoirs` (`oil/OilReservoirs.OLD_TYPE`) is migration-only | `reservoir/ReservoirData` |
| Oil recovery | vanilla SavedData `eln:oil_recovery` (codec keys `boost`, `seep_time`) | `oil/OilRecovery` |
| Oil ponds done | vanilla SavedData `eln:oil_ponds` (codec key `lakes`: the oil lakes whose pond was placed or skipped) | `oil/OilPonds` |
| Spills still coming out | vanilla SavedData `eln:spills` (codec key `spills`: each its vessel's `cells`, the blocks that stood there (`was`), the game time it burst (`since`), the water it placed (`own`), the `parts` still to place, `all` its buckets) | `oil/Spill` |
| Tutorial sign texts | `<world>/EA/tutorialSign.txt`, read only (the `.xml` reader is commented out) | `sixnode/tutorialsign/TutorialSignElement` via `Utils.readMapFile` |
| Block entities | nothing persistent | `node/NodeBlockEntity` |
| Tank Minecart contents | the entity's own data, key `tank` (in the chunk) | `oil/TankCart` |
| Pressure tank car contents | trainmod's railcar state (`TrainmodRailcar` in the entity's data and on its dropped item's `minecraft:custom_data`), key `tank` | `compat/trainmod/PressureTankCar` |
| Machines at other mods' block entities (Machine API) | that block entity's NeoForge data attachment `eln:machine`, in the chunk | `api/impl/MachineData` |
| Low-level circuit host placement (Machine API) | that block entity's NeoForge data attachment `eln:hosted` (key `at`, `BlockPos.asLong()`), in the chunk | `api/impl/HostFaces.HostedAt` |

- `<dim>` = `misc/Dimensions.id(level)`: overworld 0, nether -1, end 1, others the hash of the dimension id.
- Block entities (`NodeBlockEntity`, `SixNodeEntity`, `TransparentNodeEntity`, `VoxelNodeEntity`) have no
  `saveAdditional`: they look their node up in `NodeManager` by position. Their update tag carries only the
  publish packet under `elnDescription` (client sync, not saved).
- Decision (P1): nodes live outside chunk data, so unloaded chunks keep simulating, as in 1.12. (P1-DESIGN.md
  planned SavedData for nodes; the code uses EA's own file instead.)

## Lifecycle (`server/ElnWorldSaves`, registered in `Eln`)

- `LevelEvent.Load` (ServerLevel) -> `load`: parses `.dat`, else `.dat.bak`. A missing `.dat` is a save that
  crashed between its moves: then a `.dat.tmp` that is whole (read to its end, so the gzip length and CRC are
  checked) is the newest save and is preferred to the `.bak`; a `.tmp` that is not whole is ignored with a warning
  (not set aside). A `.tmp` next to a `.dat` is ignored. A file that exists but can't be parsed is renamed to
  `<name>.corrupt-<yyyyMMdd-HHmmss>` and logged as an error, so no save overwrites it (even when the `.bak` is
  good: else the next save would rotate the bad `.dat` over it); both bad -> a loud banner, the dim starts with no
  nodes. Only bad content is set aside (`isFormatError`: gzip/EOF/UTF errors or an NBT parse exception, anywhere in
  the cause chain). A file that can't be read at all (any other `IOException`: permissions, a disk error) is left in
  place and the next file is tried (so the `.bak` still loads for the session). The dim is marked loaded (saved)
  unless a file could not be read or a bad one could not be renamed; then it is blocked: every save of it is
  skipped with an error in the log, until a restart. The parsed tag is applied once:
  `NodeManager.loadFromNbt(nodes, dim)`, `config` + `wind`, `GhostManager.loadFromNBT(ghost)`, each in its own
  try/catch. Node file before chunks: block entities find their node when chunks load.
- `LevelEvent.Save` -> `save`: only for dims marked loaded (`maySave`; a blocked dim logs an error each time). Writes `.dat.tmp`, moves `.dat` -> `.dat.bak`,
  then `.tmp` -> `.dat` (atomic move when possible).
- `LevelEvent.Unload` -> `NodeManager.unload(dim)` (calls `NodeBase.unload()`, drops nodes and orphans of the
  dim) and `GhostManager.unload(dim)`.
- Chunk unload vs break (`NodeBlockEntity`): `onChunkUnloaded` sets `chunkUnloading`; `setRemoved` then leaves
  the node alone. Any other removal (break, replace, GameTest clear) calls `node.onBreakBlock()`.
- `node/NodeOrphans` (every 200 ticks): a six/transparent/voxel node whose chunk is loaded but whose block is not
  a `NodeBlock` is disconnected and removed, without drops. `/elnlab remove x y z` does it for one position.

## NodeManager (`node/NodeManager.java`)

- Node types by saved `tag` string (`registerUuid`, in `Eln`): `"s"` SixNode, `"t"` TransparentNode,
  `"v"` VoxelNode (`VoxelNode.UUID`). Never rename or unregister these.
- File layout: compound of `n0`, `n1`, ... each a node tag `{tag: <type>, ...node.writeToNBT}`. Load iterates
  all child compounds (`Utils.getTags`), key names do not matter.
- `loadFromNbt(nbt, dim)`: per node `upgradeTag` -> class lookup -> `newInstance` -> `readFromNBT` -> `addNode`
  -> `initializeFromNBT`; after all, `globalBoot()` on each. Any throwable but a `VirtualMachineError` (so a
  `LinkageError` too) while building or reading one node makes that node an orphan; the rest of the file loads.
  The same throwables from `initializeFromNBT` or `globalBoot` are logged and the load goes on.
  `saveToNbt(nbt, dim)` skips `mustBeSaved()==false` and other dims; `dim == Integer.MIN_VALUE` means all dims
  (tests). Each node keeps its last saved tag (`NodeBase.lastSaved`: the tag it was loaded from, then each save that
  worked; one tag per node held in memory): if its `writeToNBT` throws, that tag is written instead, with a WARN
  (a node never saved before is logged as missing from the save).
- Save upgrades: `registerTagUpgrade(type, op)` / `TAG_UPGRADES`, applied before the type lookup. A throwing
  upgrade logs and keeps the tag. Only one today: `"ElnToOther"` (1.12/early 26.x simple-node FE exporter) ->
  `transparentnode/energyconverter/ExporterSaveUpgrade` (commit 6b105574). It moves `cx/cy/cz/cd/NBOpaque/NBWrap`
  into `node`, maps `SNdescriptorKey` (`EnergyConverterElnToOther{LVU,MVU,HVU}`) to `eid` (group 84 ids), copies
  all other root keys into `element`, and turns `SNfront` into `others` (front + 8, grounded). Unknown key or
  no coordinates: returned unchanged (-> orphan).
- Orphans (commit 2f54a6d5): a tag with an unknown type, or whose `readFromNBT` throws, is kept raw per dim
  (`Orphan(at, tag)`, position from `node/cx..`), logged, and written back unchanged by `saveToNbt` after the
  live nodes. `addNode` at the same position drops the orphan, with a WARN. When the block at an orphan's position
  is removed for real (`NodeBlockEntity.setRemoved` without a chunk unload: broken, replaced, cleared), the orphan
  is dropped with a WARN (`dropOrphans`), so it can't come back inside whatever is built there next. Placing a
  six-node device on a six-node block whose node is an orphan is refused with a chat message (`SixNodeItem`; it used
  to remove the block). `getOrphans(dim)` returns copies.
  `TransparentNode.readFromNBT` throws on an unknown `eid` on purpose so the device becomes an orphan.
- Kept six-node sides: in `SixNode.readFromNBT` a face whose device can't be built or loaded (unknown `EID`, any
  exception) is kept raw as `{EID, ED}` (`keptSides`), logged, and written back unchanged by `writeToNBT`; the rest of
  the block loads. The side stays taken (`getSideEnable`, `getIfSideRemain`, `VoxelNode.canPlaceElement`/`markUsed`):
  placing over it is refused with a chat message, because unlike a node orphan the block still stands and a player
  would naturally reuse the "empty" face and so delete the device. Breaking the whole block discards them (logged).
  A block left with only kept faces (and, for a voxel block, no parts or imitated block) breaks at the player's
  first hit, since nothing in it can be aimed at.
- Two meanings of "orphan": `NodeManager` orphans = saved tags this version cannot load; `NodeOrphans` = live
  nodes whose block is gone.

## NBT layout of a node

| Level | Keys | Source |
|---|---|---|
| NodeBase | `cx cy cz cd` (Coordonate prefix `c`), `NBOpaque`, `NBWrap` | `node/NodeBase`, `misc/Coordonate` |
| Node | + `lastLight` | `node/Node` |
| TransparentNode | `node` {NodeBase}, `eid` (short, 1.12 device id), `element` {element} | `node/transparent/TransparentNode` |
| SixNode | `node` {NodeBase}, `cacheBlockId` (always 0), `cacheBlockMeta`, `EID0..5` (short, 0 = empty face), `ED0..5` {element}; slots past the faces (voxel blocks: devices off centre, `SixNode.SLOTS`): `EID<s>`, `ED<s>`, `EP<s>` = int[]{face, ox, oy, oz} (world voxels off the face's centre), only for taken slots. An older version ignores them (those devices are lost on a rollback). | `node/six/SixNode` |
| VoxelNode | SixNode keys + NodeBase keys copied to the root (older versions read them there), `legacy` {six-node tag}, `host` {block state}, `carved` (long[]), `parts`, `nextPartId`, `lk` (connected under stored links), `lf` (its joints are the links: links freeze, below), `ld` (edits waiting to be recorded: a list of {face, pieces, slots, points, machine faces, all, `c`: pieces left by a device's cut, each {`i` its id, `j` what the whole cable was joined to: the only joints it records; an older version ignores `c` and drops it on its next save}, `n`: pieces of a laid route, each {`i` its id, `j` int[], 4 for each piece of the same route it touches and must not be joined to: dx, dy, dz of its block, id; an older version ignores `n` and joins them}}, face -1 the block's own while it is out of the simulation), `p0..` {`kind`, `id` + part data; a cable's joints `j` and what it rests on `rest` (int[], 7 a rest: box and pad flag; absent when it rests on nothing; an older version ignores it and drops it on its next save, the cable then an ordinary air piece: voxel-cables.md, Resting cables); a cable's drawn hang `hang2` (int[]; the 11-12 layout `hang` is still read) and its slice of the route's shape `shape` (int[], voxel-cables.md, Cable shape; absent on pieces laid before it, which are drawn as before; an older version ignores it and drops it on its next save); a valve's `head` and `pin`, a pipe sensor's `pin` and `flip`: see below} | `node/voxel/VoxelNode`, `VoxelPart.read` |
| Transparent element | `others` (front + 8 if grounded), `burnt`, `burntKind`, `wrecked`, `burntValue`, `inv`, sim parts | `node/transparent/TransparentNodeElement` |
| Six element | `sixFront`, `burnt`, `burntKind`, `inv`, sim parts | `node/six/SixNodeElement` |
| GhostElement | flat `elemCoordx/y/z/d`, `obserCoordx/y/z/d`, `UUID` | `ghost/GhostElement` |

- `burnt` = `FailureCause` ordinal + 1, absent if not burnt; `burntKind` = `Failure.Kind` ordinal, only with `burnt`.
- `wrecked` (bool, only if true) and `burntValue` (double, the watched value at failure), only with `burnt`: a machine
  wrecked by its own explosion (`Wreck`, 2026-12-02). Additive: an older version loads it as plainly burnt.
- A tank's `wreckBox` (int[6]: lowest corner x y z, size x y z; only on a wreck): the box it burst with, drawn as one
  torn shell from its lowest corner while every block of it is still its wreck. Additive: an older version draws each
  block's own wreck.
- `inv` (`Utils.writeToNBT(nbt, "inv", inv)`): list of `{Slot: byte, item: ItemStack.CODEC}`; empty slots
  omitted. One class for both node kinds: `node/ElementInventory` (subclasses `SixNodeElementInventory`,
  `TransparentNodeElementInventory`).
- Sim parts: `INBTTReady.readAll/writeAll(nbt, lists...)` (commit fa67a291) visit every `INBTTReady` in the
  element's load/component/process lists with prefix `""`. Keys are `<name><suffix>`: `NbtElectricalLoad`
  `<name>Uc`, `NbtThermalLoad` `<name>Tc`, `NbtResistor` `<name>R` (missing -> high impedance). Elements add
  their own keys after `super`.
- Data logger (board #45): `store` {`ticks` long, `period` int (ticks a point), `emitted` long, `c<ch>t<tier>mean`
  / `min` / `max`: the held buckets, oldest first, two bytes (a half-float) each; tier 0 has only `mean`}, and per
  channel `ch<n>min`, `ch<n>max`, `ch<n>unit`. A logger saved before 2026-10-30 (`logslog` bytes, newest first,
  `logssamplingPeriod`, `logsmaxValue`, `logsminValue`, `logsunitType`) is replayed into the store on load
  (`ElectricalDataLoggerElement.migrate`). Prints: `samplingPeriod`, `channels`, `c<n>min/max/unit`, `c<n>points`
  (mean, min, max halves per point, oldest first); old prints (`log` bytes) still draw (`DataLogs.fromNBT`).
- Bus I/O Module: per terminal n (0-8) `t<n>bus`, a byte, its channel 0-15 (absent, or any other value: unused), and
  `t<n>out` (absent: in). The named channels' `t<n>name` of the unreleased first field bus is ignored. Bus values are not
  saved: the writers put them back one tick after load.
- Fluid node contents (`FluidSaves.put/get`): `<prefix>W`, `<prefix>A`, `<prefix>U` (water and air kg, energy J) as
  always, plus `<prefix>S`, a compound of the other species by key (`{"eln:crude_oil": kg}`), only when the node holds
  any. Saves without it load as water and air. A key that names no defined species loads as a placeholder liquid under
  that key (`SpeciesRegistry.forSave`, logged once) and is written back unchanged, so a removed datapack loses nothing.
  A species key that is a mixture alias (`eln:crude_oil`) loads as its parts, dead (without its gases, the rest
  renormalised), so nothing saved bursts on load.
  `<prefix>Fv` (int, `FluidSaves.FORMAT` = 2; a pipe part's `fv`) marks a save by the fluid core. Without it the energy
  is the legacy solver's: on load it is taken at the temperature the legacy Flash finds for it and recomputed by the
  core there (its vapour energies differ by up to ~40 kJ/kg), so nothing jumps. One-way: an older build reads the core's
  energies as its own.
- A broken tank's item (Baughn 2026-11-25): the item component `eln:tank_contents` (`oil/TankContents`, codec keys
  `W`, `A`, `U` (water and air kg, energy J, full doubles), `S` (other species by key, kg; absent if none), `Fv` (the
  FluidSaves format the energy was taken in), `V` (the vessel's volume, m^3; informational: placed, the contents go into
  the tank's own volume), and what it read when taken: `kelvin`
  (informational), `pascal`, `contents`, `composition` (the tooltip's)). Saved with the stack wherever stacks are (inventories, item
  entities, chests) and synced to clients. Placed, it goes through `FluidSaves.array`/`restore` as a saved node does
  (a missing `Fv` is a legacy energy, an unknown species key is kept, corrupt contents heal at the local ambient: the tank asks `Ambient.kelvin` itself, a node loading, `FluidSaves.loadingAmbientK`). A tank item
  without it is a fresh tank. Placed tanks save as before (`vessel*`).
- A Tank Minecart (entity `eln:iron_tank_minecart` / `eln:alloy_tank_minecart`, `oil/TankCart`; Baughn 2026-11-25):
  vanilla's minecart data plus `tank`, its contents as the tank item's component (`TankContents.CODEC`: `W`, `A`, `U`,
  `S`, `Fv`, `V`, and what it read), restored through `FluidSaves` as a tank item is. Absent: a fresh cart (air at
  1 atm). Saved with the entity in the chunk. Docked or not makes no difference: the cart always holds its own node;
  the Tank Loading Station's block entity saves nothing and docks the cart again when both are loaded.
- A pressure tank car (entity and item `eln:iron_pressure_tank_car` / `eln:alloy_pressure_tank_car`, trainmod railcars;
  Baughn 2026-12-07): trainmod's car data, and in its railcar state (`TrainmodRailcar`) `tank`, the contents as the
  Tank Minecart's (`TankContents.CODEC`). Kept current after every change (each heat step, each fluid step while
  docked), since trainmod saves the state on a chunk unload before it tells the car it is removed. trainmod copies the
  state onto the car item a broken car drops (`minecraft:custom_data`, `TrainmodRailcar`) and back onto a car placed
  from it; broken, `tank` follows the tanks' drop rule (removed if fresh or over its burst pressure). Absent: a fresh car.
- Oil pump and tar sand separator (2026-11-11): each one's tank is a fluid node saved as `vessel*` (with `vesselFv`),
  and its outlet node behind the flange keeps the old PortBridge stub's key (`discharge*`, `outlet*`), so a stub's
  contents load as the outlet's. An older save's `tank*` (an 8- or 4-bucket fluid tank) is read only when `vesselW` is
  absent and goes into the vessel at the ambient (crude dead, as its cuts). Written back as `vessel*` only.
  `oil_pump_legacy_tank`, `oil_separator_legacy_tank`.
- Industrial resin collector (2026-11-14): the same (`DeviceOutlet`): its basin is saved as `vessel*`, its outlet
  node under the old stub's key `latexOut*`. An older save's `tank*` (a 4-bucket tank of latex) is read only when
  `vesselW` is absent and goes into the basin at the ambient, with its `carry` (latex made and not yet a whole mB;
  no longer written). The basin is the old tank's size at its rated 95 % fill, so a full tank loads with air over
  it. `resin_collector_legacy_tank`.
- Carbon black burner (2026-11-14, `DeviceInlet`): its fuel vessel is saved as `fuelInVessel*`, and the stub behind
  its flange keeps the old PortBridge stub's key `fuelIn*`. An older save's `tank*` (a 4-bucket fluid tank) is read
  only when `fuelInVesselW` is absent and goes into the vessel at the ambient; `drainCarry` is no longer read or
  written (under 1 mB). The vessel is the old tank's size at its 90 % filling level. `carbon_burner_legacy_tank`.
- Gas turbine (2026-11-14, `DeviceInlet`): its fuel vessel is saved as `fuelInVessel*`, and the stub behind its top
  flange keeps the old PortBridge stub's key `fuelIn*`. An older save's `fuel*` (a 16-bucket fluid tank) is read
  only when `fuelInVesselW` is absent and goes into the sealed vessel at the ambient, with the air that fits over it
  at 1 atm; its `fuelfixup` is dropped (under 1 mB). `fuelBank` is fuel heat (J) taken out of the vessel and not
  yet burnt. `gas_turbine_legacy_tank`.
- 230V compressor with latex ports (2026-11-14, `DeviceInlet` + `DeviceOutlet`): its IN vessel is saved as
  `latexInVessel*`, its OUT vessel as `latexOutVessel*` (`DeviceOutlet.keys`), and the nodes behind its flanges keep
  the old PortBridge stubs' keys `latexIn*` and `latexOut*`; `latexOwed` is latex a pressing used that the next fluid
  step takes out. An older save's `latexInTank*` and `latexOutTank*` (4-bucket tanks of latex) are read only when
  that vessel's `W` key is absent and go into the vessels at the ambient. `compressor_legacy_tanks`.
- Desulfuriser (2026-11-14, `DeviceInlet` + `DeviceOutlet`): its IN vessel is saved as `cutInVessel*`, its OUT
  vessel as `cutOutVessel*`, and the nodes behind its flanges keep the old PortBridge stubs' keys `cutIn*` and
  `cutOut*`. An older save's `cutInTank*` and `cutOutTank*` (1-bucket tanks) are read only when that vessel's `W`
  key is absent and go into the vessels at the ambient. `desulfuriser_legacy_tanks`.
- Polymeriser (2026-11-14, a sealed `DeviceInlet`): its feed vessel is saved as `butadieneInVessel*`, the node behind
  its flange keeps the old PortBridge stub's key `butadieneIn*`, and `butadieneCharge` is the butadiene drawn toward
  the next Raw Rubber (mB as liquid). An older save's `butadieneLiquid` and `butadieneGas` (the feed tank's two
  counts, mB) are read only when `butadieneInVesselW` is absent and go into the vessel at the ambient, with the air
  that fits over the liquid at 1 atm. `polymeriser_legacy_feed`.
- Steam cracker (2026-11-14, two `DeviceInlet`s and two `DeviceOutlet`s): its vessels are saved as
  `gasolineInVessel*`, `steamInVessel*`, `butadieneOutVessel*` and `gasOutVessel*`, the nodes behind its flanges keep
  the old PortBridge stubs' keys `gasolineIn*`, `steamIn*`, `butadieneOut*` and `gasOut*`, and `steamCharge` is the
  steam drawn toward the cracking (mB). An older save's `gasolineTank*`, `steamTank*`, `butadieneTank*` and
  `gasTank*` are read only when that vessel's `W` key is absent and go into the vessels (the steam at 450 K, the rest
  at the ambient; in the sealed ones the air scaled to what fits); `steamCarry`, `butadieneCarry` and `gasCarry`
  (each under 1 mB) are no longer read or written. `steam_cracker_legacy_tanks`.
- Flare stack (2026-11-11): its tank is a fluid node saved as `vessel*` (with `vesselFv`), plus `carry`. An older save's
  `tank*` (a 4-bucket fluid tank) and its flange stub `inlet*` (PortBridge) are read only when `vesselW` is absent and
  go into the vessel at the ambient (crude dead, as its cuts); a fluid no species names is dropped. Written back as
  `vessel*` only. `oil_flare_legacy_tank`.
- Fuel heat furnace (2026-11-11): its tank is a fluid node saved as `vessel*` (`FluidSaves.put`, with `vesselFv`), plus
  `bank` (heat drawn and not yet given, J) and `residueShare`. An older save's `tank*` (a 2-bucket fluid tank) and its
  flange stub `fuelIn*` (PortBridge) are read only when `vesselW` is absent and go into the vessel at the ambient (crude
  dead, as its cuts); a fluid no species names is dropped. Written back as `vessel*` only. `fuel_furnace_legacy_tank`.
- Pipe sensor devices (`PipeTransmitterElement`, ids `eln:six_node@6402`-`6404`: pressure, temperature, steam
  quality, hidden items `pipe_*_transmitter`; placed by the pipe sensor items): `scale` (full scale, double), plus the
  gate output's keys. Pipe sensors fitted on pipes before 2026-11-02 stay `PipeSensorPart`s (voxel part kind
  `pipe_sensor`, voxel-cables.md) and load and read as before.
- Fitting pins (plan #653, 2026-11-29; voxel-cables.md "Fitting pins"): a `valve` part's `head` (int, the way its head
  points, a Direction 3D value; written only when it isn't the old way: up, or east on an upright pipe, so an absent
  key reads as before) and `pin` (true: wired by its pin; written only when true); a `pipe_sensor` part's `pin` (its
  head's way is its `outlet`, in `at` as before) and `flip` (true: reversed, its dial or band on the head's other side,
  2026-12-09, voxel-cables.md "Reversing a sensor"; written only when true, so an absent key loads unreversed as every
  sensor before, and an older jar ignores it and draws it unreversed). An old pinless valve's or sensor's `wire` (int, the id of the nearest
  piece of the signal cable the nearest-cable rule chose for it at its first connect under this jar; it keeps that
  cable, so a cable laid nearer later doesn't take it over; absent until it has had a choice, cleared with its pin). A valve or sensor saved without `pin` loads pinless, on the
  nearest-cable rule, until a wrench turn or a signal route laid to it gives it its pin, which is then saved. An older jar
  ignores both keys (the valve's head drawn up again, the fitting on the nearest-cable rule). Cable joints may hold a
  TERM_FITTING with the fitting's block offset appended (`{kind, -1, x, y, z, dx, dy, dz}`, a pin whose tip is on the
  block's face); implied, so recorded afresh at every connect.
- Links freeze (todo #681; docs/voxel-cables.md, Stored links): a voxel block's `lf` (int 1) says its cables' joints
  `j` are its links: written once it has connected with `[cables] linksFrozen` on, and kept. Loading needs no upgrade: a
  block saved with `lk` (since routing phase 3a) is adopted as saved, implied joints included (what the rules had at its
  last connect); a block without `lk` (saved before 3a, or frozen by Stasis since) connects once under the rules and
  keeps what they find as its joints. In a block with `lf`, a joint a rule finds by itself under the rules (the switch
  off, or an older version) is linked but not saved, so switching back and forth never turns a contact into a link. An
  older version ignores `lf` and rebuilds the links by its rules (its implied joints recorded again); the next frozen
  load adopts them. Once cables may rest on cables, that rollback would wire resting cables by contact: the freeze is the
  rollback floor for supports.
- Signal processor: no new keys for the bus; its channels are in `expression`, claimed again on load. A
  `bus.<dye name> = ...` line's stateful functions are saved under `equation.bus.<dye name>.`, as other components'.
- Data logger: per channel n `busc<n>`, a byte, the bus channel 0-15 it records (absent, or any other value: its
  wire), claimed again on load. The unreleased named `bus<n>` is ignored.
- Auto Miner: `AMSPitemsToDrop` (2026-11-10), a list of item stacks mined and waiting for room in its chest; absent
  when the queue is empty (and in older saves). Its pipe segments are ghosts with id 1 (`PIPE_GHOST_UUID`; 1.12 gave
  each its height); a segment an older version made at y = -1 (id -1, the machine's own) is renumbered at the first
  tick after load.

- Machine API (`api/impl/ElementHost`, any element with `Machines.forElement`): `api.machine.bufferJ` (energy
  delivered and not yet used, J), `api.machine.celsius` (with a heat model), `api.machine.trip` and
  `api.machine.tripTicks` (a trip in its cooldown), `api.machine.running` (true when saved running: it runs on at
  once if the line is in range at the first step, no power-up hold), `api.machine.lastTrip`, `...lastTripMeasured`, `...lastTripLimit`,
  `...lastTripBurns`, `api.machine.burnt` (true when it burnt and wasn't repaired: loaded, it is burnt again, if its
  spec still burns; absent: not burnt); its parts: `api.machine.powerUc`, signal gates `api.machine.in<i>Uc`, `api.machine.out<i>Uc`,
  `api.machine.drive<i>highImpedance` / `U`, a producer's `api.machine.emfUc` / `U` / `Istate`. Taken back at the
  first tick (after the element's own ratings); absent keys: a fresh machine.
- Machines at other mods' block entities (`ElnApi.machines()`): no node is saved (`MachineNode` is unsaved). The
  block entity's attachment `eln:machine` (under NeoForge's `neoforge:attachments`) holds `hostedAt` (where it was last
  hosted, `BlockPos.asLong()`) and a compound `state` with the
  machine keys above (`api.machine.bufferJ`, `celsius`, `trip`, `tripTicks`, `running`, `lastTrip*`, `burnt`; not the parts'
  `...Uc`, which live in the node). It is written from the live machine whenever the chunk saves
  (`MachineData.SERIALIZER`; the node marks the chunk unsaved when the state moved, without `setChanged`, which would
  update comparators), or from the state kept when the node went; nothing is written for a block entity never hosted.
  Loaded with the block entity and taken back at the node's first step, as an element's.
- Electrical machines (macerator, compressor, magnetizer, plate machine, tar sand separator) since the Machine API:
  `powerOn`, `progressJ` (the item in hand, J; absent before: it starts from 0), and the machine keys above;
  `electricalLoadUc` is no longer written or read (a node voltage, solved again on the first step).
- FE exporter since the Machine API: `energyBuffer`, `inPowerFactor`, and the machine keys; `loadUc` and
  `powerInResistorR` (its resistor, now the machine) are no longer read. Both its older saves load
  (`wp11_legacy_exporter_save`, `wp11_exporter_old_save`).

Solar panels (2026-11-25): `pvU` (last operating voltage, a warm start) and `panelTc` (panel temperature, Tc scale);
saves before carry `powerSourceP`/`powerSourceUmax`/`powerSourceImax`, which are ignored (re-derived each tick).
MPPT charge controllers (six_node@8000/8001, 2026-11-25): `chargeVolts` (the charge voltage), `chargeAmps` (the most charging current) and `ratio` (the
converter's ratio, a warm start), plus the loads `pvPosUc`, `pvNegUc`, `batPosUc`, `batNegUc`.

## Real-world voltages (2026-11-06)

The tiers moved from 50/200/800/3200 V to 48/230/400 V and 11 kV, signals from 0-50 V to 0-5 V (Baughn). Nothing in
the save format changed: cable and device numbers follow from the constants on load. A DC-DC converter writes
`tierGen` = 1; one read without it (saved by an older EA) is rewound once by its windings' tiers
(`TransformerElement.rewindForRealVoltages`: 50 -> 200 V wound 1:4 becomes 5:24, 800 -> 200 V 26:15, 800 -> 3200 V 2:55;
coils are only added) and marked `legacyCore` (the inventory as loaded): it doesn't saturate until a player changes its
windings or core. The Variable DC-DC Converter saves `tapTurns`. An isolated converter reads `isIsolated` before the
base reads its components, so its two sources' states load (they were dropped before).
Player settings saved in volts (breaker trips,
source targets, signal levels) are left as they were (Baughn).

## Cable specs (2026-11-06, Wires stage 3)

A voxel power cable (tiers 1-4: 48 V, 230 V, 400 V, 11 kV insulation; tier 7: 1 kV, 2026-11-25, saved by its name
"1kV Cable", its kit `cable_kit_1kv`, its hidden six-node descriptor six_node@2068) carries a `CableSpec`: `mm2` (an index into
CableSpec.MM2) and `col` (a DyeColor id) beside `tier`. A piece saved without them is its tier's preset (2.5 mm² brown,
1.5 mm² black, 1.5 mm² grey, 0.5 mm² red; 1 kV: 1.5 mm²): every cable laid before specs. On the network the two bytes follow the tier
byte of a power cable. A cable kit keeps a non-preset spec in its custom data (`mm2`, `col`); a kit without them is
the preset. The breaker saves `tripAmps` and the fuse holder `rating` (0: the cable's or the fuse's own, as before).

## Ids that must never change

- `src/main/resources/eln-ids.json`: `"<1.12 item>@<damage>"` (e.g. `eln:six_node@<id>`, `eln:transparent_node@<id>`,
  `eln:shared_item@<id>`, `eln:ore@<id>`) -> `{name, kind, display, descriptor}`. `ElnRegistry.nameOf` takes the
  26.x registry name from `name`; generated by `script/gen_ids.py` from `golden/1.12/inventory.json`. Registry names are what saved item stacks and
  blocks refer to.
- The 1.12 damage id is the device id: `eid` / `EID<n>` in node NBT and in client packets
  (`node/DescriptorRegistry.getDescriptor(int legacyDamage)`). Renumbering a device orphans every saved copy.
- Descriptor keys of 1.12 (`EnergyConverterElnToOther*`) are only read by `ExporterSaveUpgrade`; keep them.
- 26.x additions follow the same rule: e.g. `eln:transparent_node@5568` (`computer`, group 87) and its items
  `eln:floppy_disk`, `eln:applications_disk` (`robotics/Robotics`).
- Removed devices keep their entry (and so their id and registry name) in `eln-ids.json`, unregistered, e.g. EA copper
  ingot (`shared_item@513`, 2026-10-11), EA copper ore and the copper tools and armour, and the 48V/230V heat turbines (`transparent_node@257` `50v_turbine`, `@264`
  `200v_turbine`; Baughn 2026-11-23), and the first servo layer's Linear Servo Drive (`transparent_node@5504`
  `linear_servo_drive`) and Floor Sensor (`six_node@7494` `floor_sensor`; 2026-12-27). Never give such an id or name to a new device. A saved node of a removed device
  loads as a kept orphan (unknown `eid`, above), so it is written back unchanged; vanilla drops its block and item stacks
  as unknown registry entries. A removed six-node device is one face of a block that loads: the face is kept, taken
  and written back unchanged. Tested by the GameTests `wp10b removed heat turbine *`, `wp10b removed servo drive
  linear_servo_drive` and `wp10b removed floor sensor floor_sensor`.
- Removed with the servo layer, never in `eln-ids.json`, and not to be used again either: the blocks `eln:servo_rail` and
  `eln:station_marker`, the items `eln:track_kit` and `eln:elevator_disk`, and the entity `eln:elevator_car` (never
  saved). Vanilla drops them as unknown registry entries. A stopped car's floor ghosts (UUID 0x5E7A,
  observer the drive) were ordinary saved ghosts: they load, and stay as invisible thin plates one can stand on, as no
  machine is left to take them away. A click on one does nothing; breaking it removes it.
- Block-entity alias: `eln:energy_converter_eln_to_other_entity` -> `eln:transparent_node` (`ElnRegistry`), for
  chunks saved while the exporter had its own BE type.

## CableConverter (six-node cables -> voxel cables)

- `node/voxel/CableConverter`: `plan(SixNode)` (dry run, or why skipped), `convert(SixNode)`, `revert(VoxelNode)`,
  `revertKnuckles(VoxelNode)`. Convert keeps the full six-node tag in `VoxelNode.legacy`; revert restores the
  cables from it and keeps the devices as they are now. Cable U/T/burnt carry over to the parts.
- On load: only if config `[cables] convertOnLoad` (default false, `ElnConfig`). `ChunkEvent.Load` queues the
  chunk and its neighbours; `ServerTickEvent.Post` converts up to 2000 blocks per tick. Skipped blocks stay six-node.
- Manual: `/elnlab voxelcables convert|dry|revert <r>` (`gametest/LabCommands`, report in `eln-voxelcables.txt`).

## Tests

- Every GameTest case: `ElnGameTests.persistence` after `measure()` runs `gametest/Reload.node` on each node in the
  bounds: save, unload, build a fresh node from the tag, save again; any difference except keys ending `Uc` or
  `State` (`Reload.isTransient`) fails. It calls `readFromNBT` directly, so it does not cover `upgradeTag` or orphans.
- `src/test/java/mods/eln/node/NodeSaveLoadTest.java`: unknown type kept and re-saved byte-equal over two round
  trips; unknown transparent `eid` throws and is kept; orphans stay in their dim and are dropped on `unload(dim)`;
  a `LinkageError` orphans only that node; a node whose save throws keeps its loaded, then last saved, tag.
  `dropOrphans` forgets only the orphans at its position.
- GameTest `orphan six-node block: kept on placement, dropped with the block` (`gametest/cases/SixNodeBreakCases`).
  (Added in 948ac491 asserting the loss; reversed in 2f54a6d5.)
- `src/test/java/mods/eln/server/ElnWorldSavesTest.java`: unreadable `.dat` and `.dat.bak` are renamed aside;
  a bad `.dat` with a good `.bak` loads the backup and leaves it untouched; a missing `.dat` is not corruption; with
  no `.dat` a whole `.tmp` beats the `.bak`, a truncated one is ignored, and a `.tmp` beside a `.dat` is ignored.
  A file that can't be read (a directory in the test) is left in place and blocks saving; a truncated `.dat` is set
  aside; `isFormatError` tells the two apart.
- `src/test/java/mods/eln/node/six/SixNodeLoadTest.java`: `readFromNBT` does not connect (the loader does, once);
  a face with an unknown device id is kept, re-saved equal over two round trips, and its side stays taken.
- `src/test/java/mods/eln/transparentnode/energyconverter/ExporterSaveUpgradeTest.java` (jqwik): every field
  carried, extra keys go to `element`, unplaceable tags unchanged, `NodeManager` loads an old exporter and
  re-saves it as `"t"`.
- GameTest `wp11 legacy exporter save` (`gametest/cases/Wp11Cases`): old tag through `loadFromNbt` in a world.
- GameTest `voxel block with only a kept face can be broken` (`gametest/cases/SixNodeBreakCases`).
- GameTests `converted ...` / `reverted ...` (`gametest/cases/CableCases`, `ConvertCase`): convert and revert.

## Gotchas

- Renaming an NBT key, a sim part's `name`, or a `tag`/`eid` silently resets that state on old worlds. Add a
  fallback read or a `registerTagUpgrade` instead.
- Inventory sizes: `Utils.readFromNBT` drops slots `>=` the current size. Removed 1.12 slots stay as hidden slots
  (e.g. cable slot in `GroundCableElement`, `EnergyMeterElement`, `ElectricalSensorElement`,
  `ThermalSensorElement`, `PowerSocketElement`) so old items survive and drop on break.
- Unknown `VoxelPart` kinds read as null and are dropped from the next save.
- Nodes in unloaded chunks keep running; code touching neighbours must check `level.isLoaded`.
