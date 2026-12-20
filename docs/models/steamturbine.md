# EA small steam turbine models (48V / 230V Steam Turbine)

> Ported to Java (board #44): the model is a class in src/cadmodels/java/mods/eln/cad/models, generated at build time
> (docs/cad.md); the Python script, its commands and its own atlas are gone (the shared palette replaces the atlas).


What: models for the `48V Steam Turbine` and `230V Steam Turbine` (`mods.eln.oil.SteamGenerator*`), replacing the heat turbine placeholders
(`turbineb`, `turbinebblue`, removed with the heat turbines 2026-11-23). Registered in `Wp10aContent.registerSteam` as `steamturbine50v` / `steamturbine200v`.

Design: a compact turbine-generator set on a skid, shaft running front to back.
- Front (node front, XN): the generator end. Ribbed steel stator with end bells, cooling fins (2 on 48 V, 4 on 230 V) and a
  tier paint band (green 48 V, blue 230 V, the cable colours), on cradle feet. A terminal box on its z- flank (left, seen from the front)
  feeds a bus duct along the skid rail to the back.
- Back (front.back(), XP): the turbine. A cast-iron scroll (volute) casing whose radius grows round the shaft, end covers,
  rear bearing and a governor housing with a tier-painted lid. Copper shaft coupling between turbine and generator.
- Top: the steam inlet, an iron pipe's 4 px bore the whole way (Baughn: the standard for this tier), drawn as a laid pipe:
  up out of the scroll past a tier collar, across to the middle, up to a laid pipe's flange (radius 2.75 px) on the top
  face, bolted (4 bolts 48 V, 6 bolts 230 V). A pressure gauge on the bend faces the front.
- Exhaust (z+ flank, right seen from the front): when venting to air, part `vent` draws an open outlet tube (no rain cap);
  when a condenser stands against that side, part `exhaust` draws a duct and bolted flange on the z+ face that joins the
  condenser (`SteamGeneratorElement` routes its turbine nozzle to the condenser vessel, or to a venting exhaust node when none is attached).
- Electric out: steel terminal plates flush with the front and back faces, from the floor up 4 px, 7 px wide, with
  three copper studs and a tier stripe, where EA's floor cables (LRDU Down) join.
- 230 V is bigger: shaft 0.5 px higher, generator radius 4.5 vs 3.75 px, scroll radii 3.25-5.5 vs 2.75-4.75 px, up to
  15.75 px tall vs 14.5.

## Files
- `SteamTurbine` RESOURCES` writes `assets/eln/model/steamturbine{50v,200v}/` with `steamturbine*.obj` + `.mtl`
  (parts `main`, `shell`, `rotor`, `vent`, `exhaust`; one material `atlas`) and `tex.png` (64x32 atlas of 8 procedural 16x16 cells: steel, darksteel,
  castiron, copper, brass, paint (tier colour), glass (gauge face), rubber).

## Not done
- Done: inventory icons of their own (`textures/item/50v_steam_turbine.png`, `200v_steam_turbine.png`; tools/icons).
- Done: the shaft and coupling are a second part, `rotor` (origin on the shaft axis in `steamturbine*.txt`), which
  `SteamGeneratorRender` turns at 360 degrees/s times the shaft speed (synced, eased): a subtle sign it's running.
- Done: the scroll casing and its end covers are part `shell` (2026-12-03), drawn with main and torn open when the
  turbine is wrecked by a burst (`TransparentNodeDescriptor.wreckShell`, gl/Tear).
