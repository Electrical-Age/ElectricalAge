# Simulation

Scope: the server-side simulator (electrical MNA, thermal network, process lists, failures), how devices plug into it,
its invariants and the tests that guard them. Everything here is **server** only; clients see published values.
Fluids, logic-chip equations and voxel cables get pointers only.

## Driver and timesteps

- `src/main/java/mods/eln/Eln.java`: `simulator = new Simulator(0.05, 1 / electricalFrequency, electricalInterSystemOverSampling, 1 / thermalFrequency)`.
  Defaults (static fields in `Eln.java`; `ElnConfig` is registered for other balancing/sim knobs): electrical 20 Hz (dt 0.05 s), inter-system oversampling 50, thermal 400 Hz (dt 1/400 s).
- `ServerAboutToStartEvent` -> `simulator.init()` (fresh `RootSystem`, lists cleared), then adds `WindProcess` and
  `FluidWorld.reset()` as slow processes. `ServerStoppedEvent` -> `simulator.stop()`.
- `ServerTickEvent.Pre` -> `simulator.tick()` (1.12 ran it in phase START). Registered before `NodeServer`'s Pre
  listener (`src/main/java/mods/eln/node/NodeServer.java`), so a tick simulates first, then publishes nodes.
- `Simulator.probe` (`TickProbe`) and `RootSystem.stageNs` are timing hooks for the gametest `CableBench`.

## One tick (`src/main/java/mods/eln/sim/Simulator.java`, `tick()`)

1. `BusNet.tick()` (when `tickFieldBuses` is true, the default): last tick's field-bus writes become this tick's values.
2. `slowPreProcessList`, dt 1/20.
3. Interleaved loop over `callPeriod` (0.05 s), scheduled by `electricalTimeout`/`thermalTimeout`:
   - electrical step: `mna.step()` then every `electricalProcessList` entry with `electricalPeriod`;
   - fast thermal step: `thermalStep(thermalPeriod, fast connections, thermalFastProcessList, fast loads)`.
   At defaults: 1 electrical step and 20 fast thermal steps per tick.
4. One slow thermal step, `thermalStep(0.05, ...slow lists)`.
5. `slowProcessList`, dt 0.05 (iterates a copy: processes may add/remove themselves).
6. Queued failures (see Failures). Only here may the simulation be changed safely.

Guard: `SimulatorTimingTest.simulatedTimeTracksGameTime`, `SimulatorTimingTest.stepsPerTickAreRegular`
(`src/test/java/mods/eln/sim/`). Gametest `SimTickCase` checks the sim on the real server tick.

## How devices join the simulation

| Element list (`SixNodeElement` / `TransparentNodeElement`) | Simulator call |
|---|---|
| `electricalLoadList` | `addElectricalLoad` -> `RootSystem.addState` |
| `electricalComponentList` | `addElectricalComponent` -> `RootSystem.addComponent` |
| `electricalProcessList` | `addElectricalProcess` (every electrical step) |
| `thermalLoadList` | `addThermalLoad` (fast or slow list by `ThermalLoad.isSlow()`) |
| `thermalConnectionList` | `addThermalConnection` |
| `thermalProcessList` (six) / `thermalFastProcessList` (transparent) | `addThermalFastProcess` |
| `thermalSlowProcessList` (six only; transparent has none) | `addThermalSlowProcess` |
| `slowProcessList` | `addSlowProcess` |
| `slowPreProcessList` (transparent only) | `addSlowPreProcess` (before the electrical step) |

- `NodeBase.connect()` -> `connectJob()` -> element `connectJob()`; `disconnect()` -> `disconnectJob()` removes the same.
  Element `connectJob` is a no-op while the node `isDestructing()`; `TransparentNode` skips a burnt element.
- Links between neighbouring nodes: `NodeBase` (`tryConnectTwoNode`) creates an `ElectricalConnection` (an
  `InterSystem` resistor, R = sum of both loads' Rs) and a `ThermalConnection`, recorded in a `NodeConnection`.
- Voxel cables register per conductor in `src/main/java/mods/eln/node/voxel/CableNet.java` (`addToSimulation`):
  line-ready loads, slow thermal loads. See voxel-cables.md.
- `NodeBase.isAdded()`: node is in the simulation. `NodeBase.simulationVeto` (static, null in this repo; set by an
  external freezer such as Stasis Delvers): if it returns true, `connect()` only does `visualConnect()` and the node
  stays out. `disconnect()` of a non-added node still drops neighbours' links (`dropConnections`).
- `NodeBase.timeScale` (26.x, static, null in this repo; set by Stasis Delvers for its acceleration fields): how
  many times faster time runs at a node. `ElectricalMachineElement` checks it once a second and multiplies its speed-up
  by it (as boosters do: the resistor drops, so the machine draws that much more power and finishes that much sooner,
  for the same energy per item). Test: `wp10a_macerator_in_a_3x_acceleration_field`.

### Machines on elements (`api/Machines.forElement`, `api/impl/ElementHost`)

An element builds its machine in its constructor; the machine's power terminal (an `NbtElectricalLoad` with a
cable's small Rs), signal gates, resistor (or source) go into the element's lists. In one tick:

1. slow pre-processes: the machine's `beforeStep` plans the step (`MnaMachine.applyBeforeStep`: the load for what
   the owner asked last tick, or the source on or off);
2. the electrical step;
3. slow processes: the machine's `afterStep` (inserted first in the element's list: it books the step's energy,
   updates the state, runs trip listeners), then the element's own processes, where the owner takes or gives;
4. queued failures: a `burnsOnOvervoltage(Machines.BURNS_OUT)` trip burns the element through `Failure` (kind MACHINE). An element back
   in the simulation unburnt (repaired, or the burn called off for a worse failure nearby) repairs its machine.

So the owner works between `afterStep` and the next `beforeStep`, as `MachineCore` wants, whatever order the element
adds its processes in. Faces: `RelativeFace` against the element's `front` (`api/impl/Faces`). One machine per
element; a bus face gives it a bus port, which `TransparentNode` links to a voxel bus cable on that face. Converted so far: the electrical machines
and the FE exporter. Tests: `api/ElementHostTest`, `MachineApiCases`, `Wp11Cases` (exporter).

## MNA (`src/main/java/mods/eln/sim/mna/`)

- `RootSystem.step()`: `generate()` (only if `addComponents`/`addStates` non-empty: `generateLine` -> `generateSystems`
  -> `generateInterSystems`) -> `interSystemOverSampling` x every `IRootSystemPreStepProcess` -> `SubSystem.stepCalc`
  for all -> `stepFlush` for all -> root `ISubSystemProcessFlush` (Line inner voltages).
- Any add/remove calls `breakSystems` on the touched `SubSystem` (and its inter-system neighbours): its parts go back to
  the root's pending sets and are rebuilt lazily on the next step.
- `SubSystem`: one connected component. Its matrix (fluidcore's `Sparse`) is factored by `SparseFactors` (sparse LU,
  Markowitz order with threshold pivoting; until 2026-12-23 a QR inverse and a dense LU, 2 ms per rebuild at 157
  states, now 0.04), and the step solves with the factors; a row of the inverse is solved for when first read and kept
  until the next rebuild. `SolverEquivalenceTest` compares it with the dense solver, kept in the tests
  (`DenseInverse`). It is rebuilt when `matrixValid` is false (`rebuildCount`; `matrixVersion` counts rebuilds and low-rank
  updates). Low-rank updates (`SubSystem.lowRank`, 2026-12-10): a plain `Resistor`/`ResistorSwitch`/`NbtResistor`
  whose resistance changes within 100x (both at most 10 Mohm) is noted by `setR` (`noteConductance`) and applied before
  the next solve as a Woodbury correction on the factors as built (`applyChanges`); the inverse's reads (`solve(pin)`,
  `getTh`, `drivingPointOhms`) take the same correction (`inverseAt`). Larger changes, more than 8 changed resistors, a
  near-singular update, Lines, `ElectricalConnection`s and every structural change rebuild (an abstracted connection's
  change reaches its two SubSystems through `InterSystemAbstraction`'s plain half-resistors: low-rank in both). A load following its line
  every tick (pumps, batteries, Machine API consumers) rebuilt circuits of 100-150 states every tick before
  (`LowRankTest`). Singular matrix (a pivot row of exact zeros, or an entry not
  finite) -> all states 0; with no path to ground, rounding decides whether that is noticed, else the circuit floats
  at some voltage with the voltages across its parts right. `getTh` (a Thevenin equivalent through a
  voltage source, the pre-step processes' read) is one solve, Rth = -1 / the inverse's diagonal at the source's current state; it changes no
  source. A device with two terminals (a panel, a converter's side) reads both at once, `getTh(a, b)`: with `getTh` for each,
  every terminal saw the other as a stiff source, and on a circuit without a path to ground a panel swung between two
  answers for ever (`PvCurveTest.aPanelWithNoPathToGroundSettlesAtOnce`). `solve(pin)` keeps its
  right-hand side between the probes of a pre-step (#789: 274 pre-step processes x 50 oversamples rebuilt it from every
  `simProcessI` per probe, 4.3 ms a tick on Incognito, 1.3 after): valid while the matrix version holds, dropped by
  `stepCalc`; `VoltageSource.setU` writes its own row (`sourceSet`), and the dot product skips only the zero rows, so a
  read is bit for bit a rebuilt one (for a finite inverse) (`MnaPropertyTest.keptRightHandSideMatchesARebuiltOne`). Anything else that
  changes a `simProcessI` contribution during the pre-step must go through the matrix (`dirty()`) or `setU`;
  `RootSystem.step` drops the kept side before the pre-step, so writes between steps are fine. `simProcessI` must be
  idempotent for fixed states (`ISubSystemProcessI`). `addToI` superposes (1.7.10 assigned).
  Diodes (`ResistorSwitch.isDiode`): up to `DIODE_PASSES = 3` re-solves per step on polarity change.
- Components (`mna/component/`): `Resistor`, `ResistorSwitch`, `VoltageSource` (adds a `CurrentState`), `Capacitor`,
  `Inductor` (backward Euler), `PowerSource`, `Transformer` (ideal, one SubSystem, one current state, symmetric), `Monopole` (abstract,
  one pin), `InterSystem` (a `Resistor` that may be split), `Line`, `DelayInterSystem2`, `InterSystemAbstraction`.
  `mna/process/`: `PvSourceBipole` (solar panel: `sim/PvCurve`'s single-diode curve met with the Thevenin load line
  each pre-step iteration, safeguarded Newton), `PowerSourceBipole` (constant power within Umax/Imax; the solar panel's
  source until 2026-11-25), `BuckConverterProcess` (the MPPT controller: two ports coupled from both Thevenin
  equivalents, a lossy buck with an output limit; its ratio set each step by `sim/MpptTracker`), `TransformerInterSystemProcess` (isolating transformers).
- States (`mna/state/`): `VoltageState`, `CurrentState`, `VoltageStateLineReady` (`ElectricalLoad` extends it).
  Flags: `setCanBeSimplifiedByLine(true)` (cables, poles, downlinks, CableNet), `setAsMustBeFarFromInterSystem()`
  (capacitors/inductors: their SubSystem is seeded first), `setAsPrivate()` (never merged with public states).
- `/elnlab mnastats` (`RootSystem.costReport`): the SubSystems by size, the pre-step processes by kind, and since its last call
  the stage times and matrix rebuilds a step (`SubSystem.rebuildNanos`), with the SubSystems that rebuilt most, and the
  low-rank updates a step with the changes that rebuilt instead, by reason.
- Line collapse (`generateLine`, `Line.newLine`): a line-ready state with exactly two `Resistor`s is folded with its
  neighbours into one `Line` (R = sum), never through a diode (the SubSystem has to see it to switch it); inner states are recomputed in `Line.simProcessFlush`.
- Size limit `maxSubSystemSize = 100`: past it, components with `canBeReplacedByInterSystem()` are left out, unless both ends are in already; leftovers
  become `InterSystemAbstraction` (half-R + `DelayInterSystem2` to ground on each side, coupled by Thevenin
  equivalents in `DelayInterSystem2.ThevnaCalculator`; `getTh` for each side).
  A non-resistor left straddling two SubSystems is logged and left unsimulated (1.7.10 threw ClassCastException).
  The coupling is iterative: a split network settles geometrically, most within 100 steps, a few in a thousand in
  500 to 700 (`MnaPropertyTest.slowSettlersReachTheDcAnswer`). `RootSystem` walks its pending states and components
  in insertion order (LinkedHashSet), so the split, and the simulation, is the same from run to run (it used
  HashSets of identity-hashed objects: the split, and how fast it settled, varied with the JVM).
- `MnaConst`: `highImpedance` 1e9, `ultraImpedance` 1e12, `noImpedance` 1e-9.

## Thermal network (`ThermalLoad`, `ThermalConnection`, `Simulator.thermalStep`)

- Explicit Euler. `Tc` is K above 20 C (`PhysicalConstant.Tamb`: a fixed scale, so limits, saves and displays are
  absolute); each load relaxes through `Rp` to its `ambient` (same scale), which `Ambient` (biome x 25 C, cooler above
  y 80, blended into a depth curve underground, 90 C in the Nether; config `ambient`) stamps when the device joins the
  simulation (`TransparentNodeElement`/`SixNodeElement.connectJob`, `CableNet.addToSimulation`). GameTests hold it at
  20 C (`Ambient.fixedC`; `AmbientCases`). On the server, `Ambient.celsius` keeps a loaded position's value for
  `REFRESH_TICKS` (100 ticks; the fluid world asks for every device each step) and an unloaded one's (from the world
  generator) until the level unloads, the server stops or a level holds 65536 positions. A device joining within
  the window stamps the kept value. Pipes, tanks and machines' outlet vessels ask before every fluid step, on the
  server thread, and set it as a wall in the core's solve (`FluidNode.wallUA`, `wallT`; a pipe's iron has its own
  temperature between): the solve's threads only read the node. A tank box's wall is at its blocks' mean ambient
  (`TankGroup.stepping`, once a step for the box, by whichever block steps first; Jade shows that mean). The air a
  network's vents draw in is at the ambient of its first vent, blocks ordered by x, then y, then z (not by height, nor
  by the order devices joined in: `FluidWorld.Plan.outside`), asked for before each step too (`FluidWorld.refreshAir`).
  Each opening meets the air at its own height, at 1 atm (`FluidWorld.Air`), so a hole at a tower's foot drains it if air can get in above
  (a closed riser holds up to 10 m of water: a hole passes one stream, no bubbles back); the core
  gives the gas inside a node no weight, so neither has the air outside (no draught by height: `VentHeightTest`, GameTest
  `pipe_burst_foot_drains`). GameTests `ambient_tank_*`, `ambient_breather_*`,
  `ambient_new_pipe_air`. `Rs` per connection half (flow `dT/(Rs1+Rs2)`), `C` J/K.
- Fast loads step 20x per tick at 1/400 s; slow loads (`setAsSlow()`: six-node and voxel cables, poles, downlinks, resistor, diode) once at 0.05 s.
- `addThermalConnection` between a fast and a slow load only prints `addThermalConnection ERROR` and drops it.
- `checkThermalLoad(Rs, Rp, C)` throws if `C < getMinimalThermalC = 3 * thermalPeriod / (Rs || Rp)` (so at least
  C Rs >= 3 dt). It uses the fast period even for slow loads, and sizes each load alone: a junction can still pass
  the limit (#760), which the substeps below catch.
- Stability and substeps (#760): explicit Euler is stable while `dt * lambda_max(C^-1 L) <= 2` (per connection, not
  per load: the minimal C keeps one connection's share at 1/3, so up to six connections). `thermalStep` gathers, in
  its own loops, two valid bounds and takes the smaller: per edge, `max_i sum_j g_ij (1/C_i + 1/C_j) + 1/(Rp_i C_i)`
  (tight for a light load among stiff ones; connections/3 at the minimal C), and Gershgorin, `2 sum_j g_ij / C_i +
  1/(Rp_i C_i)` (tight for a stiff load among light ones). It returns how many equal substeps the next step needs
  (usually 1, at most 32, a one-time log line past that); after a load or connection joins, the next step gathers it
  first by a pass of its own (`substepsNow`); a C, Rs or Rp changed in place counts one step late. A split step
  (`thermalStepSplit`) runs the processes once, holds their heat (and `moveEnergyTo`'s) over the step, and recomputes
  connections and Rp loss per substep; `Pc`/`Prs` are the step's averages. The whole list splits, so one stiff
  junction makes every load in it step more finely (more accurately; also across GameTests running together). Heat
  conducted by processes (`ThermalResistor`) is not in the bound. Guards: `ThermalPropertyTest.slowJunctionsStayStable`,
  `heatedSlowJunctionsBalanceEnergy`; GameTest "a short cable piece at a junction of 3 stiff thermal loads stays cool".
- `/elnlab thermalscan` (`sim/ThermalScan`) writes to the server log, per list, the degree histogram, loads whose own
  step `dt sum g / C` passes 1 with their neighbours, `dt * lambda_max` of their networks, and the substeps now
  (#760, Incognito 2026-12-14: no fast load over 0.92; slow networks up to 1.82).
- Heat input: `movePowerTo(W)` counts for one step of the load (call once per its step); `moveEnergyTo(J)` is folded
  in as J/dt at the load's next step, correct from any rate. `ThermalLoad.ambientSink()` = an infinite reservoir per device, at its ambient (`sinkAt`).

## Failures (`src/main/java/mods/eln/sim/process/destruct/`)

- `ValueWatchdog` subclasses (`ThermalLoadWatchDog`, `VoltageStateWatchDog`, `BipoleVoltageWatchdog`,
  `ResistorPowerWatchdog`, `ShaftSpeedWatchdog` in `Mechanical.kt`) burn a budget by overflow x seconds x per-instance `rand = Utils.rand(0.5, 1.5)` (default budget 2;
  `ThermalLoadWatchDog`'s is its limit's own number of K s, over the reference, ~550 K s at 850 K, and `setBudget(K s)` sets another, as
  the Still Pot's shell does); one-tick "joker".
  All are put on `slowProcessList` in content code.
- Trip -> `IDestructable.fail(cause, value, severity)` -> `Failure` keeps the worst per device and calls
  `Simulator.queueDestruct`. End of tick: failures grouped by `FaultNetwork.of(node)` (nodes reachable via
  `nodeConnectionList`); only the highest `severity()` per network runs `destructImpl()`, the rest `cancelFail()`, then
  `FaultNetwork.relieve` re-arms every watchdog of that network and clamps temperatures to the limit. Decision
  (Baughn): one failure per network per tick, so a short burns the weakest cable, not the whole run.
- `Failure.outcome(kind, cause, ...)`: burn in place (`IBurnable`, repair via `Repair`) or pop/arc flash/explode. A
  transparent-node machine that explodes stays as a wreck (`Wreck`, Baughn 2026-12-02): the blast spares its block, its
  ghosts and what they stand on; it is burnt and wrecked, its own fluid nodes let out (`TransparentNodeElement.onWrecked`; lumped pipe stubs stay the run's), drawn
  blown apart (`GlFrame.wreck`), gives nuggets when broken, and is rebuilt only with `failure.wrecksRepairable`.
- Element NBT: `burnt` (cause ordinal + 1), `burntKind`; a transparent element's `wrecked`, `burntValue`.
- Burnt (`IBurnable.isBurnt`; Baughn: a damaged machine should tick, but should stop doing useful things): the node
  calls the element's `connectBurntJob` instead of `connectJob`. Only its thermal loads and the thermal connections
  with both ends among them join the simulation, so it cools to ambient through Rp; no process, watchdog or electrical
  part runs, and its faces carry nothing. Elements that run a process from `initialize` skip it while burnt (heat
  furnace, electrical furnace). Its light goes out. Right-click: a meter reads it, anything else repairs it or says
  the repair part (`Repair.onActivated`); `hasGui` is false, `NodeMenus.menu` refuses, an open screen closes
  (`ElnNodeMenu.stillValid`). Client: no looped sounds, no render `refresh` (animation, particles). `BurntCases`.
- Repair part (`Repair.defaultPart`): the descriptor's `repairPart` (item name) if set, else by kind: ELECTRONICS and
  electrical MACHINE failures a Cheap Chip, other MACHINE failures a Copper Thermal Cable, TRANSFORMER a Cheap
  Ferromagnetic Core, CAPACITOR a Dielectric, ROTATING an Electrical Motor, the rest one of the same item. Jade shows
  the cause and the part on a burnt device.

## NBT of sim parts

Elements save all lists with `INBTTReady.writeAll/readAll(nbt, lists...)` (`src/main/java/mods/eln/misc/INBTTReady.java`),
prefix `""`, so keys are `name + suffix` and names must be unique within one element:
`NbtElectricalLoad`/`NodeVoltageState` `<name>Uc` (float); `NbtThermalLoad` `<name>Tc` (float, NaN/inf -> 0);
`NbtResistor` `<name>R`; `ResistorSwitch` `<name>R`, `<name>State`; `VoltageSource` `<name>U`, `<name>Istate`;
`Inductor` `<name>Istate`; `PowerSource` `<name>P/Umax/Imax`; `PowerSourceBipole` `P`, `Umax`, `Imax` (no name);
`NbtBatteryProcess` `NBPQ`, `NBPlife` (no name); `NbtFurnaceProcess` `<name>Q`, `<name>gain`, + `Fire` `<name>fire`,
`<name>fireLighting`, `<name>fireAir`, `<name>fireBed` (both default to `<name>fire`); `RegulatorProcess` `<name>errorIntegrated`, `<name>target`; `NbtElectricalGateOutputProcess`
`<name>highImpedance`, `<name>U`; `NodeElectricalGateInputHysteresisProcess` `<name>state`. See persistence.md.

## Other simulators (pointers)

- Fluids: `src/main/java/mods/eln/sim/fluid/` (`FluidNetwork` delegates all stepping to `CoreStep` / `fluidcore.Network`, `Flash`, `Water`, `EaUnits`,
  `Species`, `SpeciesRegistry`), stepped by `src/main/java/mods/eln/fluid/FluidWorld.java` as a slow process; devices
  join with their node's connectJob (the Tank Loading Station, a block entity, while a cart is docked). Tests: `FluidCoreTest`, `FluidPropertyTest`, `MultiFluidTest`,
  `MultiFluidPropertyTest`. See content.md for pipes/oil.
  A tick of the networks (`FluidWorld.process`) has three parts: `FluidNetwork.begin` on the server thread (which
  step this tick: its own, or a background one started, awaited or applied), `run` on any thread (the network's state
  into its core, `CoreStep.load`, and the core's solve), `finish` on the server thread (results onto nodes and
  edges), in the list's order. `CoreStep.solveAll` runs a tick's solves on `fluidcore.FluidPool`, the server thread
  among its threads (`-Deln.fluidThreads`, 4 at most by default; under 0.3 ms of expected work, on the server thread
  alone): the solves cost the server thread the largest network or their sum over the threads, whichever is more.
  Networks share no node or edge, and what the core shares feeds no result: per-thread caches and deadlines
  (`WaterAir.VAP_CACHE`, `Network.HARD`), tunables nobody writes in the game, and diagnostic counters (`Sparse.REBUILDS`,
  `Limiter.WORST`, `FluidNode.SOLVES`). So the result is the serial one (`FluidPoolStepTest`). `load` and the solve read nothing of
  `FluidWorld`: a node's NaN guard, whose warning asks where it is, runs in `begin`. A network over `CoreStep.heavyNanos` a step (5 ms, `-Deln.fluidHeavyMs`) is stepped across ticks on two
  background workers instead (its results a tick late). `/elnlab fluidstats` gives the server thread's wall time
  per tick (preparing, solving, applying; beside it, sharing the runs out to their pieces and the devices' own steps; not
  rebuilds between steps), the networks' own time on whichever thread, and the background workers'.
  A state is solved once: the step's end leaves every node solved in the network's core, a game node copies it
  (`FluidNode.takeSolved`), and a run's piece copies its run's (`FluidNode.takeShareOf`). Each tick, only a node
  something wrote into (`update()`) solves on its own, and a piece whose level or port pressure is read.
  A device joining, leaving or changing marks the world dirty; the next step (or query) rebuilds it in two parts.
  Queries made during the step and while the traces and the devices' `afterFluidStep` read it (`FluidWorld.inStep`)
  wait: they see this step's networks and edges, and the rebuild comes at the next tick
  (`fluid_rebuild_asked_after_the_step_waits`).
  `FluidWorld.plan(devices)` is pure topology from the devices' `fluidPorts/fluidJoins/fluidLinks/fluidVents/fluidFlows`:
  the couplings (`FluidWorld.couples`, the one coupling rule: a port on the block in front of the other's face,
  facing back, at the same spot `at`, on another node; placement asks it through `FluidPlacement.partners`), the pipe
  runs (lumpable nodes coupled or joined), links, vents, flows and the network partition. It touches no contents and
  makes no lumps or networks (pure as long as the devices' getters are; a heat exchanger slices itself on its first
  `fluidLinks`). Its lists keep the devices' order, which `apply` builds in, so the networks and their sums come out
  as before the split; `Plan.dump` is its canonical form, nodes named by `FluidNames` (level, block, voxel part id or
  the node's place in its device), the same whatever order the devices joined in. `apply(plan)` has the side effects,
  in this order: each run's lump written back into its pieces (not a run handed back for editing; a piece taken out
  gets its share too and is in no new run, so a broken pipe's contents are deleted: Baughn 2026-11-25), `abandon()` on
  every old network (its core's owed wall heat onto the nodes, `carryWall`; also in `reset`), new lumps summed from
  their pieces and seeded with the max of their `slowSteps` and `stallNow` and the sum of their `wallCarry`, then the
  networks, edges, vents and flows. Every network is rebuilt; `apply` marks where one whose part of the plan didn't
  change could be kept. The GameTest harness checks every test's plan with the devices in their order, reversed and
  shuffled, and that the built networks have the plan's runs and networks (`ElnGameTests.fluidTopology`); unit tests
  in `FluidWorldRebuildTest`.
  Species (Baughn 2026-11-03: fluids are data): water (id 0) and air (1) are built in on `Water`'s numbers; others come
  from datapack JSON (`SpeciesLoader`, content.md). A node holds `mWater`, `mAir` and `extra[id - 2]`, plus energy.
  `Flash` splits each condensable species at T by Raoult within its miscibility group, from the node's whole
  composition (non-iterative: the gas space is the root of one piecewise-linear equation); liquids stack in layers by
  density (one per group); `pressureAt` weighs the layers above a port. A port draws the gas above the liquid, else the
  layer at its height, blended across a band at each interface. A pipe's open end on a side face is an opening as tall
  as its bore (`FluidPort.span`, `FluidEdge.spanA/B`): it passes liquid as far as it is wet, and the pressure through it
  is the mean over it (`FluidNode.pressureOver`), so a part-full run delivers at its far end (Baughn 2026-11-03: it held
  its puddle until half full). Device flanges are points. An opening coupled to a point port is two one-way edges
  (FluidWorld): out of the opening its wetted mix at the wet mean, into it what the other port gives (liquid at the wet
  mean, gas at the opening's height as a point: `FluidEdge.entrySpan`), so a dead-ended pipe drains while gas comes
  back over its liquid (Baughn 2026-11-03; `pipe_sealed_run_drains`). Two point ports across a horizontal face (one
  facing up, the other down: a riser on a boiler's or a tank's top, a run down onto a turbine's top inlet, a tank on a
  tank of another kind: tanks of one kind merge into one vessel) are one edge with the upper side as a, and the core's
  counter-current exchange on it (`Network.Edge.exchange`, `FluidWorld.EXCHANGE_PER_K` x the coupling's conductance):
  the liquid the upper's port draws runs down through the face while the gas the lower's port draws comes up, volume
  for volume, whatever the pressure flow through the edge does. The ports' windows gate it, wherever the ports draw (a
  Boiler's dome flange at 0.97 of its height, a Flue's collar, a Steam Generator's or Steam Oven's inlet at 0.5: none
  until liquid reaches them). Each step scales it by water's viscosity over the liquid's at the upper port
  (`CoreStep.exchangeScale`; water 1, never over 1), so a thick oil or cold residue swaps no faster than it could run
  down. Its water is booked by phase (`Edge.exLiquid/exVapour`): a boiler's steam meter reads the steam going up, not
  that less the condensate coming back. Baughn's Large Boiler (2026-12-08): the steam rising through its top port took
  ~0.2 bar, which held its riser's condensate up (62 % full); `large_boiler_riser_drains_into_the_boiler`,
  `pipe_sealed_riser_drains_into_a_tank`, the replay `ReplayTest.boilerRiserDrainsThroughTheExchange`. Pipe-to-pipe
  couplings are inside a run and links (valves) are single edges. An upright link (a valve in a riser, scaled by its
  opening; a junction's vertical arm, whose counter-flow pair alone won't drain against a steam drop) gets the
  exchange as an edge of its own, no stream through it, between its two sides (a valve: each pipe at the valve's
  height; a junction: an arm's end and the junction's top, or the junction's floor and an arm's end;
  `FluidDevice.Link.upper`, `FluidWorld.exchangeEdge`); a pressure valve gets none. A step whose start finds no liquid
  at the upper port or no gas at the lower (under `Network.EXCHANGE_FLOOR`, 1e-9 kg) leaves that exchange out, flux
  and slopes, for the whole step (`Edge.exchangeOn`; `ScenarioTest.anExchangeWithNothingToExchangeIsLeftOut`): a dry
  riser costs nothing. A flooding cap (the exchange scaled down as the gas flow through the face rises, so fast steam
  carries the condensate up instead) is a known later refinement. Liquid counts by volume against a node's room; each
  layer's volume moves at most half a band a step; a node gives at most half of each layer (and of its gas) a step.
  With water and air alone every step is bit-identical to the two-species core it replaced (checked on 400 random
  networks), and `mLiquid()`, `mVapour()`, `pVapour()` and `FluidEdge.fLiquid/fVapour/fAir` stay water's and air's;
  `FluidEdge.fSpecies` carries every species. Devices save a node with `FluidSaves` (W/A/U plus `<prefix>S`); fluids map
  to species in `fluid/FluidSpecies` (with kg per mB); `EaUnits.add/drainLiquid/drainVapour/vapourAvailable` move a
  species in and out; `FluidNode.energyAt(T)` is a node's whole contents' energy (heat exchange). Tanks' sight glasses
  draw each liquid layer in its species' colour.
  All stepping (20 Hz) is delegated by `FluidNetwork` to `CoreStep` / `fluidcore.Network` (see
  `spec/README.md`). `CoreStep` copies node masses/energy and edge parameters into the core, runs
  `fluidcore.Network.step`, and copies updated states and edge flows back. Pumps are one-way edges from a sump with a head (`FluidEdge.boost`); a curved pump
  (the condensers' `CondensatePump`) is set each step to the chord from where it runs now on its curve to its shut-off
  point (boost H0, open the chord's slope). Steeper than the curve over that stretch, it neither overshoots the settled
  point nor pumps past the shut-off. A chord from free flow overshot every step near the shut-off against a tight feed,
  and the pipe flipped between two pressures (`CondensatePumpTest`, `CondensatePumpPropertyTest`). Iron pipe holds
  0.03 L per block (tunable, not geometry); saves record the volume and older ones are rescaled on load.
  Device sources and sinks (todo #498): mass a device writes into a node between steps lands as one lump at the next
  step's start (a small node sawtooths, an exchanger behind it passes the burst at too little NTU, the network never
  sleeps, and a lump written into a pipe run is lost if the run is rebuilt before the step). A `FluidDevice.Flow`
  (`fluidFlows()`) is a prescribed flow inside the implicit step instead: the world joins it like a vent, to its
  network's air, as a `FluidEdge.Kind.FLOW` edge (the core's `Network.Kind.FLOW`: a source passes exactly `rate`
  of its mix, `shares` by species id at `kelvin`, each species as a gas; a sink takes `rate` of its node's draw by
  `phase`, smoothly less as it runs dry; `minPa`/`maxPa` gates). The device sets it before each step and books from
  `delivered` (kg/s over the tick, so kg = delivered x dt; from what the core moved: a sink gets only what is there, a
  step cut short delivers less) after it. `FluidWorld.edgesOf` leaves flows out (callers ask whether a node is piped or
  sum its pipes); `flowsOf` has them. A source's species are in the core's set whether it runs or not (no rebuild on
  toggle). A steady source lets its network sleep. Tests: `pipe_flow_source_survives_rebuild`, `FlowSourceTest`.
  Users: the gas turbine's exhaust (`GasTurbineElement.exhaustFlow`, air at EXHAUST_T into its 4 L casing; the rate
  carries what earlier steps didn't deliver, and the heat is booked from what was delivered). Its casing was 40 L for a
  while to soften the lump; saves carry `exhaustV` since then and load rescaled to the current casing at their pressure
  (`gas_turbine_exhaust_volume_rescale`); saves without it are a 4 L casing's.
- `src/main/java/mods/eln/solver/Equation.java`: expression parser/evaluator for the math chip (`ElectricalMathElement`)
  and `AnalogChips.kt`; not part of the MNA.

## Invariants and their guards

| Commit | Invariant | Guard (`src/test/java/mods/eln/...`) |
|---|---|---|
| e0a454db | A `Line` ending at ground flushes ground as 0 V and is never an inter-system link | `sim/mna/TopologyTest.lineEndingAtGround`, `groundedLinesOnALargeChain`; also `MnaPropertyTest.lineCollapseKeepsThePhysics` |
| 5973f322 | A line-ready run grounded at both ends is not collapsed | `sim/mna/TopologyTest.lineGroundedAtBothEnds` |
| 94782ece | A removed `Monopole` leaves its pin (`breakConnection`) | `sim/mna/DcCircuitTest.removedMonopoleLeavesTheCircuit`, `MnaPropertyTest.monopoleIsAConductanceToGround` |
| 948ac491 | Solver = independent dense MNA + KCL; Line/InterSystem/topology changes keep physics; thermal conservation | `sim/mna/MnaPropertyTest` (6 properties, `RandomNet`), `sim/ThermalPropertyTest` (5) |
| 494ca0d4, 25827ba3, #760 | Closed 3D grid at minimal C (Rp infinite) stays finite, its C-weighted temperature variance never grows tick by tick (provable: dt lambda_max <= connections/3 <= 2), the spread ends no higher. The max-min spread may overshoot for a while (14 % seen), so it is not checked per tick | `sim/ThermalPropertyTest.loadsAtTheirMinimalCapacityStayBounded` |
| #760 | Slow junctions of 1-6 loads at their smallest allowed C (short cable pieces, fast-sized devices) keep their C-weighted variance; heated ones balance energy exactly through split steps | `sim/ThermalPropertyTest.slowJunctionsStayStable`, `heatedSlowJunctionsBalanceEnergy` |
| b052e0a0 | One failure per network per tick | GameTest only: `src/main/java/mods/eln/gametest/cases/BurnChainCases.java` ("burn chain overheat" asserts one of 6 cables burns; "burn chain overvoltage" reports). No JUnit test covers `FaultNetwork`. |

## Unit tests covering the sim (`src/test/java/mods/eln/sim/`)

`SimHarness` (Eln defaults), `SimulatorTimingTest`, `ThermalTest`, `ThermalUnitsTest`, `ThermalPropertyTest`,
`AuditFixesTest`, `ElectricalDevicesTest` (diodes, transformers, resistor heating), `TransformerMotorTest`,
`XfmrDualSourceTest`, `FireTest`; `mna/DcCircuitTest`, `mna/TransientTest`, `mna/TopologyTest`, `mna/MnaPropertyTest`
(+ `mna/RandomNet`, test-only `mna/component/TestConductance`, `TestCurrentSource`); `fluid/FluidCoreTest`,
`fluid/FluidPropertyTest`. jqwik failures persist in `build/jqwik-database`. See testing.md.

## Gotchas

- Mixed fast/slow thermal connection is silently dropped (`ThermalTest.fastSlowConnectionIsSilentlyDropped`).
- Never change the simulation from inside a step (watchdog, process): queue it (`queueDestruct`) or defer to a slow process.
- `Simulator.tick` copies `slowPreProcessList`/`slowProcessList` before iterating; the other lists are not copied.
- Two INBTTReady parts with the same name (or two nameless ones) in one element overwrite each other's keys.
