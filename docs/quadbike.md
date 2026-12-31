# The quad bike

Baughn's brief (2026-12-30): "closer to a mobile base. Not the fastest option, but one with a fair bit of storage", a
crafting table, an EA charger running off the gasoline engine and an 8-bucket tank. The floodlight, the crafting table and
the second seat are modules, each in its own slot, so the base recipe is cheaper.

Code:
- `src/main/java/mods/eln/quadbike/`: `QuadBike`, the entity; `PowerPost*`, what it powers a camp through; `QuadBikePhysics`, the numbers; `VehicleModule`, what a
  module is; `QuadBikeMenu`; `QuadBikeLoad`, what its item carries; `QuadBikeShape`, what the game knows of the model.
- The model: `src/cadmodels/java/mods/eln/cad/models/QuadBikeParts`, with `LoftKit` for its curves.
- Client: `client/entity/QuadBike*`, `client/QuadBikeHud`, `client/gui/QuadBikeScreen`.

The owner, trunk, paint, lamp, bag panel, fuel tank and item are shared with the other vehicles, in `vehicle/` (see
[bike.md](bike.md)).

## Rules

| Rule | Value |
|---|---|
| Driving | The bikes' rule (`BikePhysics`), 8 b/s ahead, 2 b/s back. It climbs a full block. A wall stops it; it never falls over or throws its rider. It turns only as it rolls. The rider's client moves it. |
| Water | It fords 1.1 blocks at half speed. Deeper, the engine is off and the rider walks it out at 2 b/s, without being put off. |
| Engine | It has no switch. It runs while the bike moves or something draws power, and stops 5 s after the last need. |
| Fuel | 8 buckets of what the Fuel Generator's engine burns (`FuelQuality`), from a bucket or a carried tank, in hand or through the fuel slot. A tank with water or anything that isn't fuel in it gives nothing. An empty bucket takes a bucket out if at least 99 % of the tank is one fuel; the screen's Dump button loses it all. |
| Burn | A bucket of gasoline lasts 20 min at full speed. A fifth of that is idling, the rest grows with the square of speed. Worse fuel and a fouled engine burn more. Wool cleans the stopped engine. |
| Electricity | 180 kJ a bucket, as the 48V Fuel Generator, on top of the idling burn. |
| Charger | Four slots, 400 W together, plus 100 W for each rider's worn gear (armour, headlamp, battery belt). The engine starts for an item in a slot 2 % from full, or worn gear 20 % from full; worn gear less than 2 % down doesn't keep it running. |
| Headlights | 20 W; a right-click with an empty hand while riding, or the screen. |
| Storage | 27 slots. The first eight bags or shulker boxes in them get a tab in the right-hand panel (`BagPanel`). |
| Breaking it | With anything in the cargo, charger or fuel slot only a sneaking player's hit breaks it. The item keeps the fuel, fouling, modules with their switches, and paint; the rest drops. |

These numbers can be changed in `[quadBike]` of `config/eln-synced.toml`: `speed`, `towingSpeed`, `stepHeight`, `tankBuckets`,
`minutesPerBucket`, `joulesPerBucket`, `chargerWatts`, `wornGearWatts`, `floodlightWatts`.

## Modules

A module is an item implementing `VehicleModule`. Its `place()` is LIGHT, CRAFTING, SEAT or FRAME, and each place has one
slot, so modules never compete.

| Module | What |
|---|---|
| Floodlight (LIGHT) | 50 W. Switched off until its button on the screen is used (the engine runs for it). Half a second after the bike stops, it puts light blocks 1, 5 and 9 blocks ahead, as far as nothing is in the way. Off while moving: light blocks would lag behind. |
| Crafting Table (CRAFTING) | A tab in the right-hand panel; JEI's transfer works. |
| Second Seat (SEAT) | A passenger, who looks over the driver's head, and ducks under a ceiling two blocks up. Taken off, the passenger gets off. |
| FRAME | None in EA. It is there for another mod's module. |

A mod that stops time for the bike, and so its ticks, calls `QuadBike.standStill` each tick instead (Stasis Delvers).

Another mod's module:
- says each tick what it wants in `watts()`; `tick()` tells it whether it got that, and returns whether it is working,
  which clients see (`QuadBike.working`, `QuadBikeRenderState.working`);
- keeps its state in the `data` tag, which is saved with the bike and cleared when the module is taken out;
- lets go of what it holds in the world in `removed()`, which also runs when the bike unloads: by then the bike is saved, so it
  changes neither `data` nor the trunk;
- draws itself with `QuadBikeRenderer.register(item, renderer)`; EA's own part for that place isn't shown then.

## The Vehicle Power Post

A 48 V producer of 400 W (`PowerPostDescriptor`, `PowerPostElement`; Baughn picked it from the options: "park by a small post and it
powers a lamp, pump or starter rig"). A parked quad bike plugs into the nearest one within 4 blocks that no other vehicle is at
(one that has run dry gives way; `QuadBike.feedPost`), and unplugs when it moves. The bike gives and the post takes, so nothing has to notice an unloaded or stopped
bike: the post is free again after half a second without a word. Neither side saves the connection. The post takes energy until its
buffer (40 J) is full, and then not before it is half empty, or a leak would keep the engine running. (Under 4 W the engine starts now and then; from there on it runs throughout.) Overloaded, it holds 8.3 A and the
voltage sags. The lead is drawn by the bike's renderer (`LeadGeometry`), from the cargo box or a front fender, whichever is nearer, to the gland on the post.

## Saved keys

These are in addition to `vehicle/`'s `Items` (slot 0 fuel, 1-27 cargo, 28-31 charger, 32-35 modules by place), `colors`
and `owner`: the tank's `tank` and `foul` ([quadcopter.md](quadcopter.md)), `lamp`, `modulesOff` (a bit per place) and
`module0` to `module3` (each module's `data`). The item's component is `eln:quad_bike`.

## Model and picture

It is 2.9 blocks long and 1.9 wide, on one-block wheels: between a go-cart and a car (Baughn 2026-12-30). Its hitbox is
1.8 x 1.4 (Baughn: it is meant for rough terrain, not for tunnels); nose and tail reach half a block past it. The model is an OBJ
like the machines' (`quadbike`, made and checked by `generateCadModels`; Baughn: "something that really deserves the top-tier
billing"), about 16,000 triangles (9,000 quads) as drawn, with all modules. From 32 blocks on the "details" and "tread" parts are left out. `QuadBikeRenderer` draws it part by part: a part belongs to one dye group,
or to none, or to a module (`QuadBikeShape.group`, `module`). `QuadBikeShapeTest` checks the wheels against the body, steered
and straight, and the seats, grips and click boxes in `QuadBikeShape` against the model; with `-PcadPreviews=DIR` it draws it.
Icons: `tools/quadbike/icon.py`. Riders sit in `RiderPose`'s QUAD pose. `QuadBikeHud` shows the
bikes' speedometer, the fuel, and how long it lasts; or why the engine won't run (`QuadBike.cantRun`, as on the screen).

Tests: `QuadBikePhysicsTest`, `QuadBikeShapeTest`, GameTests `quadbike_*` (`gametest/cases/QuadBikeCases`).

## The trailer

Baughn 2026-12-31: a modelled trailer with "a few blocks of space that could be used to place machines on", freeform. It is an
entity (`trailer/Trailer`) whose deck, 3 x 4 blocks and 3 high, holds real blocks. Those stand in a plot of their own far out in
the same level (`bed/PlotGrid`) and are drawn, clicked, heard and walked on where the trailer is. Nothing in `bed/` knows of
trailers except by `BedCarrier`, so another vehicle can carry a bed.

| Part | Where |
|---|---|
| The bed: which plot, whose, where it stands; saved with the level | `Beds`, `Bed`, `CarriedBed` |
| "Where is this really?", for sounds, weather, light, warmth, reach, claims | `BedCompanion`, which answers Sable Companion's questions for our beds |
| Who may use a deck, when, and what may go on it (`#eln:not_on_trailers`) | `BedRules` |
| Clicks and previews as the deck sees the player | `BedView` |
| Walking on it | `SolidDecks` |
| Hitch, towing, legs | `Trailer`, `Towing` (plain numbers), `TrailerHeading` (the driver's word) |
| Power | `HeadboardSocket` |
| Model and looks | `TrailerParts` (cad), `TrailerShape`, `client/entity/TrailerRenderer`, `DeckRenderer` |

- **The load is never in the entity.** The bed is the one with the entity's UUID (the entity knows its plot
  too, should a crash lose the list of beds, which is saved later). `/kill` or a crash can lose the entity, not the
  load: `/eln trailer list` shows such beds, `/eln trailer restore <number>` gives one a trailer again. A trailer is only broken up
  by a player and with a clear deck.
- **Towing:** it hangs on the bike's tow ball by one number, its heading, which the driver's client works out and the server
  bounds. Ahead, the axle follows; backing up, the trailer leads and the bike follows. Up to 60 degrees to the bike. It goes
  through what it clips. 6 b/s (`towingSpeed`).
- **It moves in the level's tick, not its own** (`CarriedBed.followAll`), as a mod that stops time cancels an entity's.
- **Parked** (nobody drives) it stands level on its legs, up to 1.25 blocks up. Only then can the deck be used, and only then is it
  solid. Behind a bike that stands higher it stands as high as that, if its legs reach. Where they don't reach the ground, the deck
  is shut. Raised by what is under it, or too low for its legs, its drawbar stands over or under the ball until the next ride. It parks once the
  bike has come to rest: a driver who gets off in the air leaves both falling. Alone with nothing under it, it falls too. A bike that falls into the
  void leaves it where both last had ground.
- **Power:** the headboard is solid (`Plots.BOARD`), and its socket is a Vehicle Power Post in the plot's edge, before the middle of the front row. The hitched bike
  feeds it, also while driving, instead of a post nearby. It is put back if it is blown up, and a burnt one is replaced on
  hitching up.
- **Entities don't ride along**, and none stay in a plot: drops come out at the trailer, the rest is stopped (`PlotArrivals`).

Tests: `TowingTest`, `TrailerShapeTest`, GameTests `trailer_*`.
