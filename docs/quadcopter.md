# The quadcopter

Baughn's brief (2026-12-20): a player-carrying quadcopter, "effectively creative flight, with quadcopter-style
behaviour". You ride it sitting on a children's swing that hangs underneath, and it runs on gasoline. Its tooltip is
"Not a helicopter".

Code:
- `src/main/java/mods/eln/quad/`: `Quadcopter`, the entity; `QuadPhysics`, the flight rules; `QuadShape`, the checked
  cad model; `QuadTexture`.
- Client: `client/entity/Quad*`, `client/QuadHud`, and the engine panel in `client/gui/VehicleTrunkScreen`.

The owner, trunk, paint and item are shared with the bikes, in `vehicle/` (see [bike.md](bike.md)).

## Rules

| Rule | Value |
|---|---|
| Fuel | Up to 1.5 buckets of a light liquid fuel (gasoline, naphtha), poured from a bucket in hand or through the trunk's fuel slot. The energy comes from the species' heating value. Hovering, a bucket of gasoline lasts `MINUTES_PER_BUCKET` (45 min). The burn follows the rotors' power (`QuadPhysics.powerRatio`, momentum theory: induced power, which falls a little in forward flight and rises in a climb, plus blade drag and the frame's drag). Relative to a hover: 0.99x at 4 b/s (the cheapest), 1.3x at Normal's 12 b/s, 2.5x at Sport's 18, 1.22x climbing at 5 b/s, 0.82x sinking at 5. Sport costs more only by being faster. |
| Fuel quality | Rated as the Fuel Generator's engine rates it (`FuelQuality`, the GENERATOR window). Too heavy a fuel chokes it, so it won't start, or stalls. Coking fuel fouls it. Above 0.1 fouling it sputters (misses) and loses power, and at half power or less it can't lift off. Wool on the stopped copter cleans it (`FuelQuality.cleanWithWool`, as on every engine and burner). |
| Take-off | Engine off, it sits on its skids in a 2.4 x 1 box, with the swing collapsed. Start (on the trunk screen's engine panel) spins it up over 3 s while the frame rises to the top of a 3-block box and the swing hangs. It refuses to start with no fuel, choked fuel, too little power, or no room for the tall box. Once it is running, right-click to sit on the swing. |
| Controls | DJI style. W/S/A/D set the target velocity in the heading frame; jump climbs, sprint descends; the copter turns toward where you look at up to 120°/s. Modes, cycled with J: **Normal** (proportional, 12 b/s, tilt up to 35°), **Sport** (proportional, 18 b/s, tilt up to 45°), **Cruise** (the keys nudge a held velocity by 6 b/s² and it keeps it; tilt as Normal). Climb and sink 5 b/s. |
| Flight physics | Real quadcopter math (`QuadPhysics`; Baughn 2026-12-20: a one-per-player entity can afford it). Thrust acts along the frame's up axis only, so it moves by tilting. The tilt follows a velocity controller's command with a 0.15 s lag: it tips, then goes, and flares nose up to brake. Air drag k·v² (k = g·tan 45°/18²) sets Sport's top speed at full tilt; Normal's 12 b/s is the controller's limit, held at 24°. One thrust budget, up to 2x its weight at full power: holding height comes first and the tilt gets the rest, so a fouled engine loses its dash and climb before its hover, and below half power it sinks. A climb still leaves a 10° tilt for steering, and a dive keeps half its weight in thrust, so either still brakes. 0 to 12 b/s takes about 2.5 s. Turning keeps the velocity's direction in the world (`turnBy`), so the controller banks into the turn, pulling inward by the turn rate times the speed. When that needs more than the mode's tilt (above about 25°/s at 12 b/s in Normal, where the drag shares the tilt), it slides wide and slows. The server burns fuel from its speed and climb averaged over about a second, each tick capped, because the rider's moves arrive bunched. When the rider gets off, the server carries on from the measured motion (`takeOver`). The rider's client draws the frame at its own tilt; everyone else sees the tilt that matches the motion they observe (acceleration plus drag, so turns bank it). Not modelled: ground effect (the rotors sit 2.5 blocks over the box's bottom, where it would add under 0.3 %); vortex ring state and the swing pulling on the frame (Baughn agreed to leave these two out). |
| Running dry, stalling | It just stops: the rider comes off and both fall (Baughn: "that's their own fault"). On the ground it is OFF. |
| Swing | A damped pendulum per axis from the swing bar (`QuadSwing`; Baughn 2026-12-20). It lags the copter's acceleration and is pushed back by the rider's drag, so at steady speed it hangs back at tan θ = k v²/g: 12.5° at 12 b/s, 25° at 18 (sideways, 0.7 of that); the bar's acceleration drives it at half a real pendulum's (Baughn: about half the swing looked better). Damping 0.9/s, at most 40°. Every side runs it from the copter's motion (acceleration measured in the world, so a turn swings it out), with no sync. Other players see the frame tilt as the measured motion implies (acceleration plus drag, `QuadPhysics.tilt`). The rider's client draws the physics' own tilt. Both bank in turns. The rider sits on the swung seat (`seatAt`) and leans with the chains (`RiderPose.tiltPre`/`tiltPost`, a RenderLivingEvent push/pop). |
| Hopping off | On the ground it waits, running. In the air it sinks at 2 b/s and stops when it lands. |
| Crash | Running into a wall faster than 6 b/s throws the rider off (`VehicleCrash`, sent by the rider's client). |
| Authority | The rider's client moves it, as with the boat. |

## States (`Quadcopter.State`, synced)

OFF, STARTING, WAITING (running, riderless), FLYING, LANDING (riderless, sinking), FALLING (engine stopped in the air).
Only WAITING takes a passenger. A forced mount (`/ride`) on a copter in any other state leaves its state alone.

## Saved keys

These are in addition to `vehicle/`'s `Items`, `colors` and `owner`.

| Key | What |
|---|---|
| `state` | int, the State ordinal. Saved running: OFF if it was WAITING on the ground, otherwise FALLING. |
| `mode` | int, the Mode ordinal |
| `foul` | double, 0..1 (non-finite values load as 0) |
| `tank` | list of `{species: key, mb: double}` |

## Trunk menu and network

- The trunk screen gets the vehicle's own controls through `RiddenVehicle.panel(i)`. The menu syncs it as data
  slots 4 and 5. Word 0 is the state ordinal + 1 (0 means no controls, as for the bike); word 1 is the fouling
  in thousandths.
- Menu buttons: 10 is Start, 11 is Stop (`VehicleTrunkMenu.FIRST_ACTION` and up go to `RiddenVehicle.menuAction`,
  which the server checks).
- Key `key.eln.flight_mode` (J; G is taken by Curios, GuideME and others in the pack) sends `PlayerKeys.FLIGHT_MODE`.
- Synced entity data: state, mode, fuel fill, hover endurance (s; the client has no species data), fouling, engine
  power.

## Model and picture

`QuadShape` (cad, passes the checker; `QuadShapeTest`) is in px, y up:
- The frame part pivots at the hub. Four arms with motors, rotors and octagonal guards; engine and tank; skids; a
  bar holding two chains of two links, with the seat on their ends.
- Dye groups (`QuadShape.group`): 0 frame, 1 guards, 2 seat. Defaults are EA blue, orange and red
  (`QuadRenderer.DEFAULT_TINT`).
- Dyes pick a group with the look ray against `QuadShape.pickBoxes(rise)`.

The rendered model (`QuadModel`):
- The frame drops `DROP` px onto its skids with the engine off.
- In flight it tilts by pitch and roll, while the chains hang plumb.
- As the frame comes down, the seat lands and slides forward on taut chains (`QuadShape.swing`).

The rider (`RiderPose`) sits with legs forward and hands up on the chains.

`QuadHud` shows:
- a heading tape;
- ground speed, height above ground and climb;
- an attitude ball;
- fuel and time left, the mode and its key;
- a warning when the engine is fouled.

Texture: `./gradlew quadTexture` (`QuadTextureTest` checks it). Icon: `tools/quad/icon.py`. Sound: `quadcopter_engine`
(the Fuel Generator's loop, `QuadSound`), `quadcopter_start`, `quadcopter_stall`.

Recipe: four iron plates, an iron ingot, a 48V Fuel Generator (the engine), two chains and an oak slab (the swing).

GameTests: `quad_*` in `gametest/cases/QuadCases`.
