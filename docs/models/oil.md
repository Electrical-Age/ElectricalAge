# Oil-chain device models (electric heater, boiler, oil pump, tar sand separator)

> Ported to Java (board #44): the model is a class in src/cadmodels/java/mods/eln/cad/models, generated at build time
> (docs/cad.md); the Python script, its commands and its own atlas are gone (the shared palette replaces the atlas).


EA 1.12 node OBJs (path 2 in docs/cad.md), front XN, block -0.5..0.5, floor y = -0.5. Shared pieces live in `OilKit`
(atlas, multi-part writer with `.txt` origins, `turned(meshes, k)` to put a fitting designed for the x = 0 face on
z = 16 (k=1), x = 16 (k=2) or z = 0 (k=3), terminal plate, heat pad,
dial, handwheel, bolt ring, composed preview); `Mc` is unchanged. Each script writes
`assets/eln/model/<name>/<name>.obj + .mtl + tex.png` (64x80 atlas, 20 procedural cells; `paint` = tier colour:
48 V green, 230 V blue, boiler oxide red). Run from the repo root:



| model | parts | triangles | descriptor | replaces |
|---|---|---|---|---|
| electricheater50v / 200v | main, element (coils, glowing when hot) | 708 / 814 | ElectricHeaterDescriptor (draws main/dissipator/body if present, and element) | largerheostat |
| boiler | main, shell (the drum: torn open in a wreck), level, needle | ~1330 | BoilerDescriptor (draws main/shell/body/furnace if present) | electricfurnace |
| largeboiler | main, shell (the drum), level, needle (+ .txt origins) | ~3000 | BoilerDescriptor.twoByTwo (drawn full size, 0..32 px, from the origin block) | |
| oilpump50v / 200v / 400v | main | 1426 / 1462 / ~1790 | OilPumpDescriptor (draws main) | compressora / compressorb (400v new) |
| steaminjection | main | ~1100 | SteamInjectionDescriptor (draws main) | the 48V oil pump's (until 2026-12-21) |
| tarsandseparator50v / 200v | main, rot1, rot2, oil (+ .txt origins) | ~1600 / ~1700 | OilSeparatorDescriptor (the oil, then MaceratorDescriptor's draw) | maceratora / maceratorb |

## Electric heater (`ElectricHeater`)
Power on the two side faces (model z = 0 / 16), heat out of the back (XP), nothing on the front. Front: framed window,
grille over glowing coiled elements on ceramic end insulators (3 on 48 V, 4 on 230 V), dial + amber pilot lamp + brass
nameplate on the top rail (static decoration; the regulator lives in the GUI). Tier-painted cap with a louvred vent.
Sides: floor terminal plates with a terminal box behind each. Back: copper heat pipes into a cast-iron backing plate
and a full-height heat-tinted copper contact flange (down to the floor) that presses against the boiler/column.

## Boiler (`Boiler`)
Thermal on three faces (`k = 1, 2, 3`: back and both flanks): a heat-tinted copper pad (8 px wide, floor to 4 px) on
each of those three faces of a cast-iron heat-collector base; the front (`k = 0`) carries `signalPlate()` for the
water-level signal output (`BoilerElement.getThermalLoad` returns null on `front`). Riveted horizontal drum (axis
front-back) on red saddles, dished heads, seam bands. Front head: gauge glass between brass cocks (water level),
pressure gauge. Top: steam dome with the outlet flange. z+ flank: feedwater inlet with a check valve and handwheel.
Back head: manhole.

## Large Boiler (`LargeBoiler`, 2x2x2)
Baughn (2026-11-23, todo #588): the drum is the device, not a boiler in a box, and no firebox (heaters outside feed
it through its heat plates). A riveted drum along x (r 12, 20 sides) with dished heads and four seam bands, in two
steel box-girder cradles (x 12.5 and 19.5: flanges, stiffeners, end plates, a stepped saddle and knee webs) across a
low cast-iron skid. Six heat plates, one on each lower block face of the back and flanks (one row since Baughn
2026-11-23: two rows looked bad and weren't useful), each with a heat-tinted shoe and a copper heat pipe (r 1.75,
darksteel collars at the bends) up and in to the drum: the flank pipes beside the cradles' ends into its lower flank,
the back ones into the back head, each through a darksteel flange. Crest: a steam dome over the
rear blocks whose header runs across to a riser under each steam flange (stayed to the drum), and a safety-valve dome
over the front (brass valve, lever and weight). Front head: manway with yoke, brass nameplate, gauge glass (part
level, its column from y 16 so it takes the water cell's blue half) with the level transmitter's box and line down to
the signal plate, and the pressure dial (part needle) on a siphon stalk. The feed flange's copper line climbs the
front right corner through the check valve and turns back into the drum's flank; a blowdown cock at the back head's
foot. No hitbox (its blocks are whole blocks).

## Oil pump (`OilPump`)
Power on all four faces (floor terminal plate + junction box each). Wellhead at the bottom centre over the casing:
casing-head flange with bolts, tubing head, flanged flow tee (pressure gauge to the front, discharge line with gate
valve + red handwheel to z+), brass stuffing box, polished rod, drive-head frame, cast-iron gearbox; vertical finned
motor at the back on a pedestal, tier band, terminal box + conduit, tier-painted belt guard on top. A progressing-
cavity style drive head, not a pumpjack: with the well at the block centre a beam pump does not fit one block.
The 400 V (HV orange, Baughn 2026-12-07: "heftier-looking") is the same machine built heavier: a thicker skid with a
post on a bolted pad at each corner (its outline), a taller casing flange with eight heavier bolts, the wellhead stack
and discharge line a quarter thicker, stouter drive-head posts, a bigger, taller gearbox with front ribs, a fatter
five-finned motor on a wider pedestal with two porcelain HV bushings out of its terminal box, a wider belt guard.
The 48V and 230V keep their geometry exactly (the Tier's short constructor).

## Steam injection wellhead (`SteamInjection`)
Baughn (2026-12-21): it wore the 48V oil pump's model, terminal plates and motor included, though it has no electrical
connection, and showed no steam port. Its own: a plain skid (no terminal plates), the casing-head flange with bolts at
the bottom centre over the well casing, the tubing head and its flange, the master gate valve (red handwheel on a bonnet
to z+), a gauge spool with a pressure gauge to the front, the lagged riser with two bands, and the steam inlet at the
centre of the top face (SteamInjectionElement: face up, height 1): a blue IN collar, a steel flange r 2.4 px with its
bolts to 15.9 px and an IN label, where a pipe from above meets it. Untinted (no tier paint).

## Tar sand separator (`TarSandSeparator`)
A heated twin-shaft paddle trough (conditioning mixer). Designed for MaceratorDescriptor.draw as it is:
`main.draw()`, `rot1.draw(counter, 0,0,-1)`, `rot2.draw(counter, 0,0,1)`, input item at (0, 0.4, 0) and output item at
(0, -0.5, 0) after a 0.7 scale (about 12.5 px and 2.4 px up, block centre).
- rot1 / rot2: the two paddle shafts along z (paddles staggered, helical) with equal spur gears on the z- end. Origins
  (`.txt`): rot1 x -0.140625 (48 V) / -0.15625 (230 V), rot2 the mirror, y 0.09375 / 0.109375. The gears are phased by
  half a tooth, so they stay meshed at every angle (checked over a full turn, no overlap); everything that turns stays
  inside the block and clear of `main`.
- The trough is an open basin (jacket walls, a dark liner and floor, a steel band up to the froth line; Baughn
  2026-11-03): part `oil` is its oil full (its surface at the froth line, just over the shafts, so paddles break
  through it), origin at the basin's floor; OilSeparatorDescriptor scales it in y about that to the crude tank's fill
  (ElectricalMachineRender.basin). The input item shows above it. Under the trough a sand spout and a sand tray with a pile, between the legs: the output item sits on it.
- Power on the z faces (powerLrdu: not front/back): floor terminal plates there. Tier-painted heating jacket with
  element terminals on the front, feed chute on the front rim, motor standing on a gearbox at the z+ end, froth
  overflow launder + oil outlet pipe with valve on the back (x+).
