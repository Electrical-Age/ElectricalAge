# Porting notes (1.12 -> 26.x)

Decisions taken for the 26.x port, what differs from 1.12 for players and contributors, what was fixed, and what is
deferred or still open. Subsystem detail lives in the other pages; this is the "why is it like this" page.

## Platform

| Item | 26.x | Where |
|---|---|---|
| Loader | NeoForge `26.3.0.119`, pinned (`minecraft_version_range=[26.3]`; Incognito runs .119, and trainmod needs .115 or later); bump deliberately | `gradle.properties` |
| Java | 25 toolchain (Mojang ships 25); JDK 21 also needed by the NeoForge runs | `build.gradle`, `flake.nix` |
| Kotlin | 2.4.21 stdlib **jarJar'd** in the mod jar. No Kotlin for Forge dependency: KFF 6.3.0 stops at 26.2. NeoForge picks the newest copy if several mods ship it | `build.gradle`; guarded by `gametest/KotlinRuntimeCase.kt` |
| Names | Mojang (26.x is unobfuscated) | |
| Registry | One block/item per device; no damage sub-items. The 1.12 `sub + (id << 6)` ints survive only as keys of the descriptor registries; registry names come from `src/main/resources/eln-ids.json` (generated once, now the source of truth) | `registry/ElnRegistry.java`, `registry/ElnDeviceRegistry.java`, `registry/batch/*Content.java` |
| Save/load | Block entities use 26.x `ValueInput`/`ValueOutput`; node data still lives in EA's per-dimension save (see persistence.md) | `node/NodeBlockEntity.java`, `server/ElnWorldSaves.java` |
| Rendering | No raw GL: 1.12 draw code runs on a GL11 facade that records into `GlFrame`, submitted through 26.x pipelines; also renders the same under Vulkan (see rendering.md) | `gl/GL11.java`, `gl/GlFrame.java`, `client/render/GlSubmit.java` |
| GUIs | One menu type (`eln:node`, `gui/ElnNodeMenu` + `gui/MenuSpecs`), vanilla-style screens on a layout engine with JSON layouts in `assets/eln/gui/*.json` (see networking-gui.md) | `gui/layout/Layout.java`, `client/gui/ElnScreen.java` |
| Data | Recipes, lang (`en_us` only), item tags (1.12 ore dictionary -> `c:` tags, `misc/OreDictTags`), models by datagen into `src/generated/resources` (committed); machine recipes built at runtime, tag-aware; ore and oil worldgen as data | `datagen/ElnDataGen.java`, `registry/ElnMachineRecipes.java` |
| Config | `ElnConfig` (`eln-synced.toml`, SYNCED): `balancing`, `fire`, `ambient`, `cables`, `failure`, `bike`, `anvil`, `capacitorBank`, `oilLakes`, `probe`, `introspect`. Every other balancing value is still a 1.12 default in `Eln` statics | `ElnConfig.java` |
| WAILA/TOP | Jade plugin (compile-only dependency); no TheOneProbe | `compat/jade/ElnJadePlugin.java` |

## Baughn's decisions

- Keep the 1.12 OBJ models; a remodel is a separate later project.
- The computer's screen protocol is Wire 2 (2026-11-24, after a review; the handbook's Wire page): compatibility with
  Wire 1 broken on purpose; a computer has one operator (the first player with its screen open), everyone else
  watches composed cells; refused saves stay refused (no overwrite); block-transfer registers on the screen channel;
  a canonical text subset with a C parser (rom/common/wire.c, also on the Applications floppy); menu actions as tags.
- Macerator: vanilla ore blocks (and EA lead/tungsten ore) -> raw chunks about like Fortune II (iron/gold 1-3,
  copper 3-8); a raw chunk -> one dust, 20% chance of two. 1.12 gave two dust per ore. EA lead and tungsten ores drop
  raw pieces like iron ore (`OreDropCases`).
- Burnt electrical cables are drawn burnt through (geometry: stubs, charred cut, copper core), since dyed cables
  cannot show soot.
- X-Ray Scanner recreated, not ported: 4 coloured filter slots (an ore block or what it drops, by tags only:
  `ores/`, `raw_materials/`, `gems/`, `dusts/`, `nuggets/`, `ore_drops/` in `c:` and `eln:`; coal is
  `eln:ore_drops/coal`; tungsten ore is also `c:ores/tungsten`, Baughn 2026-10-24), picture on the held item; range 7.5 (1.12: 5). `item/xray/`, `XRayCase`.
- Copper Coil (`eln:copper_coil`, new): thin winding wire; windings (inductor, resistors, rheostat, thermistor,
  DC-DC, 50V copper heating corps) take coils; copper cable is 1 per ingot.
- Thermal Insulation takes any colour of wool (`#minecraft:wool`; 1.12: white only; Baughn 2026-10-26).
- Ambient temperature by biome (Baughn 2026-10-26): loads cool towards the local ambient (`sim/Ambient`), not 20 C;
  limits stay absolute temperatures. Fluid nodes fill at it; other mods' water enters pipes and boilers at it.
- 50V/200V steam turbines work by the expansion (Baughn 2026-10-26): 0.7 x the isentropic drop from the inlet to the
  exhaust (Water.isentropicDrop), rated at 10 bar venting to air (3.5 g/s for 1 kW), casing bursts over 25 bar. WAILA
  shows the pressure efficiency; loaded under 5 bar for 30 s gives the placer the advancement Under Pressure (use a
  valve). Heat furnace fuel x2.5 (config heatFurnaceFuelFactor), stone heat furnace 4 combustion chambers, submersible
  pumps 6 / 15 bar. `oil_steam_turbine*`.
- Steam condensers (new, Baughn 2026-10-26): against a turbine's exhaust side (right of its front); a vessel cooled
  through its shell (own air cooler to the ambient, thermal cables on its sides), air ejector, condensate pump on the
  turbine's shaft out of its front flange, makeup in on top; the models join (turbine parts vent / exhaust,
  condenser ducts). Over half full it floods the turbine. `oil_steam_turbine_condenser`, `oil_condenser_floods`.
- Condensate pump curve (Baughn 2026-11-03: a turbine at its rated pressure works on its own, an overclocked one needs
  a pipe pump). Both condensers' pumps follow Q = speed x Qmax x sqrt(1 - dp / H0) (`CondensatePump`), dp the outlet
  over the vessel: H0 = 2 x the turbine's rated inlet, and 1.5 x its condensate at full power at 1.5 x the rating
  (a governed turbine's boiler sits above its rating: ~14 bar for a 10 bar turbine, AdventurAgent on live 2026-11-03;
  the first cut, shut-off at 1.3 x, flooded those condensers). Small/Steam Condenser (50V/200V turbines, 10 bar):
  shut-off 20 bar, ~4.2 / 16.8 g/s at 10 bar, 3.0 / 11.9 at 15 (5.9 / 23.8 g/s free; their turbines condense
  ~2.0 / 7.9 g/s), short of full-power condensate above ~18 bar. Plant Steam Condenser (HP, 20 bar): shut-off 40 bar,
  84 g/s at 20 bar, 59 at 30 (118 free; a full HP makes 39.5 g/s); it was 15 bar and 0.1 kg/s, which
  couldn't feed the HP's own 20 bar boiler. Its motor load now goes with the pressure it really pumps against. Speed
  still scales the flow only (the head stays at any speed). Was a straight line to a 15 bar shut-off for all.
  `CondensatePumpTest`, `oil_condensate_return_*`, `plant_condenser_pump_into_*`.
  Shut-off 1.8 x since 2026-11-14 (Baughn; it was 2 x): boilers at their full mark shut their feed floats, the
  condensate line then stands at the shut-off head, and 20 bar was over what its iron pipe works to. Small/Steam
  Condenser: shut-off 18 bar, ~4.9 / 19.4 g/s at 10 bar, 3.0 / 11.9 at 15 (7.3 / 29 free), short of full-power
  condensate above ~16.7 bar. Plant Steam Condenser: shut-off 36 bar, 97 g/s at 20 bar, 59 at 30 (145 free).
  Level control since 2026-11-14 (Baughn, from a player's plant on Incognito: two turbines' condensers on one
  condensate line to boilers at their full mark; one pump fed the boilers on makeup water passing through its
  hotwell while the other delivered nothing, and that one's hotwell filled with its turbine's condensate until it
  flooded the turbine). The pump now follows its hotwell's level: at or under the makeup's shut level (25 %) it has
  1.6 x the rating as shut-off head (16 bar on a 10 bar turbine) and 30 % of its flow, and both rise with the water
  to the whole curve at 40 %. A low hotwell's pump shuts off first against throttling feed floats and the fuller
  one delivers; under 16 bar a hotwell at 40 % passes more than its turbine's condensate, so it can't fill to the
  flood level (50 %) while its pump turns. A running condenser's level now sits between 25 and 40 % (it sat under
  25 %). Makeup alone still fills cold boilers and replaces losses, into boilers up to 1.6 x the rating. Jade's
  "Pump outlet" says "holding back, its hotwell is low" when that is why nothing flows. `ParallelCondensateTest`.
  The boiler's feed float goes with it: its opening is now the cube of the level's distance under the full mark
  (it was a straight line over the same 10 % band). The straight line was so steep at the full mark that the boiler
  took its feed in single-step gulps, the condensate line swung between 14 and 17 bar with each, and during a gulp
  both pumps delivered whatever their levels (with one turbine idling, the other's hotwell still flooded). A boiler
  on a steady feed now sits about 0.4 % under its full mark; filling from cold is as fast as before.
  Jade on both condensers (Baughn 2026-11-14): "Water level" is in the headline, as a share of the level that floods
  the turbine or drowns the tubes (100 % = half the vessel), in place of "Fill" (a share of the vessel, in the
  details); "Contents" moved to the details. A turbine burnt by its flooded condenser says "water damage: its
  condenser flooded, its water isn't leaving" (`FailureCause.FLOODED`, appended), one that took water through its
  steam line "water damage: water came in with its steam".
  Jade on both condensers, "Pump outlet": the pressure it works against and its flow there as a share of its rated
  (free) flow at its speed, or "shut off, needs a pipe pump" (Baughn 2026-11-03).
- Iron pipe works to 20 bar and bursts at 25 (Baughn 2026-11-14; it was 10 and 40). A sound 10 bar plant's
  condensate line stood over the old working pressure and smoked its warning all the time (a player's plant on
  Incognito); now the warning comes just under the burst and means it. A pipe on a live server between 25 and 40 bar
  bursts on update. A safety valve newly fitted to an iron pipe is still set to 10 bar (`PipeSpec.reliefPa`), the
  small turbine's rating; alloy pipes' valves start at their working pressure as before. `fluid_safety_valve_*`,
  `CondensatePumpTest`.
- Each opening of a pipe network (burst pipe, valve to the air, machine exhaust) meets the outside at its own height. One height
  served all: a pipe burst at a tower's foot let nothing out until its pressure could lift the water to the top of its
  run (or to the network's first vent). Now it drains, if air can get in above. `VentHeightTest`, `pipe_burst_foot_drains`.
- Small Steam Condenser / Steam Condenser vessels hold 12 buckets, as a tank block (Baughn 2026-11-03: "133 m^3 is a
  bit much for a 1m^3 block"); they were 5 / 20 L (74 000 / 296 000 mB). Saves without the "tank3" tag load trimmed:
  water over the float valve's shut level (25 %) and air over 1 atm's worth go, at the temperature they had (kept, a
  full old vessel was over FLOOD at once and burnt its turbine). The Plant Steam Condenser keeps its 60 L
  (~889 000 mB, 74 buckets). `oil_condenser_old_save_trimmed`.
- Steam condenser makeup signal (Baughn 2026-11-03: no interlock to the boiler, which the condenser can't know; the
  boiler's analog fill, through a comparator, can say when the plant wants water): a 0-5 V input on its left flank
  scales what its float valve lets in, 0 V shut; unconnected, the float valve alone as before. That flank takes no
  thermal cable now. Jade's Makeup valve says whether its signal holds it. `oil_condenser_makeup_signal`.
- Steam condenser makeup float valve: its opening goes with the cube of the level's distance under its shut mark, as
  the boiler's feed float does (2026-11-17, a player's plant whose makeup inlet was teed into its own condensate line:
  the straight-line float passed the pump's surplus back in gulps, the line swung 1.5..10 bar and the fluid network
  cost ~25 ms a step). Wide open it fills as before. `fluid_makeup_teed_into_condensate_line`.
- Shaft redo, part 1 (Baughn 2026-10-29: the old shaft turbines had no steam input; redo them on the new steam logic).
  The shaft Steam Turbine (same id) takes steam by EA pipe on top and lets it out of its back (piped on, or into the
  air); work = 0.75 x the isentropic drop from the inlet to the exhaust's pressure, onto the shaft; 16 kW at 20 bar
  venting to air (~39 g/s); automatic: 5 % droop governor (full open at 800 rad/s, shut at 840), trip over 880 (manual
  or external control: neither; Baughn: whoever takes manual control duplicates the safeties), windage 2 % of
  rated at rated speed (an unloaded turbine can't run away on the valve's leak); the 50V/200V turbines' controls and
  screen (`SteamValveControl`); casing bursts over 60 bar; water strips its blades, repaired with a cheap Turbine
  Blade Set. No fluid capability; an old turbine's tank is dropped on load. New: an 8 kW Generator (the 4 kW one is
  drawn thinner) and a 200V Shaft Motor (spins a shaft to a signal's speed, 0-5 V: 0-800 rad/s, 2 kW, 85 %).
  `shaft_steam_turbine_*`, `shaft_motor_spins_up_generator`.
- Shaft redo, part 2: plumbing (Baughn 2026-10-29). Pipe Pressure Valve (a ValvePart mode, one way along its arrow;
  relief holds the pressure before it, reducing the pressure after it; set point on its screen or a 0-5 V signal for
  0-150 bar; done as a negative boost on its link, which the network solves within the step: no overshoot). Pipe Steam
  Quality Sensor (PipeSensorPart QUALITY: % of the run's water that is liquid). Iron / Alloy Tank (3 L, 10/40 and
  100/300 bar; vapour ports on top and high on three sides, liquid underneath and low; sight glass). 200V Inline Pump
  (line low on its flanks, head 25 bar x speed^2, 0.1 kg/s free-flowing, 500 W; gas in its line: it primes itself
  through a casing vent; water within 0.2 bar of boiling at its inlet: it cavitates and rattles). `PlumbingCases`.
- Shaft redo, part 3 (Baughn 2026-10-29). LP Steam Turbine (transparent_node@274; ShaftSteamTurbineElement with
  SteamTurbineSpec.LP: 9 kW from ~1.5 bar into ~0.1 bar, big bore, H 3 s): wet steam (water over 1 % of its inlet or
  backed into its exhaust) brakes the shaft (up to half its rating) and knocks; over 10 % for 12 s at speed it strips
  its blades (Turbine Blade Set); its drain throws 3 %/s. Plant Steam Condenser (transparent_node@5300): a
  CondenserVessel (shared with the 50V/200V condensers' CondenserElement, unchanged in behaviour and NBT) fed at its
  top, back or right face centre (an LP turbine's exhaust set straight against it), 60 L, shell 40 kW at 20 K plus
  thermal cables; condensate pump and air ejector on a Shaft Motor against its side (no motor: no vacuum; air leaks
  in at 2 mg/s at full vacuum); over half full its tubes drown (vacuum lost, LP power sags). Measured: HP + LP +
  condenser +50 % work per kg over the HP venting to air, on 20 bar steam. `ShaftPlantCases`.
- Round 4 (Baughn 2026-10-29): tanks hold 12 buckets a block, and tank blocks of a tier that fill a box (A x B x C)
  are one vessel (TankGroup; any other shape stays separate one-block tanks); ports on the box's outer faces, drawing
  at their height in the box; each block keeps its share by volume (written back before a change and before saving,
  to float precision), so a broken block takes its share and saved state survives; the box draws as one tank from its
  lowest corner (shell, sight glass and water scaled; no flanges). Plant condenser: cooling-water tubes in low on its
  left, out low on its right, UA 4 kW/K. `tank_box_*`, `plant_condenser_cooling_water_full_hp`.
- Tank ports (Baughn 2026-11-03, revised 2026-12-18): a tank, lone or a box, draws a port only where a pipe or device
  meets it (a lone tank drew all seven); the ports themselves are unchanged (kits still end at them) and Jade lists
  where they are and how many are piped. Each coupled port continues the connected pipe's own diameter and metal
  straight into the shell (corner ports on a box turn toward the shell with a cuff) and seats a compact bolted collar
  (~30 % wider than the pipe) on the shell surface; the tank publishes each coupled port's pipe diameter and metal, and
  the connecting pipe skips its block-boundary flange (`PipePart.tankEnds`, set server-side via `FluidPlacement.partners`).
  `tank_flanges_where_piped`.
- Tanks keep their contents when broken (Baughn 2026-11-25; also todo #592, the portable tank for mixed fluids: one
  item, not two): a broken tank drops as its item carrying what it held (any mix, a partial fill, a gas; component
  `eln:tank_contents`, `oil/TankContents`; its tooltip only the contents and pressure, Baughn 2026-11-25), frozen while carried, and places back with it exactly (so the same
  temperature and pressure); placed against a box of its tier it joins it, the contents summed. A block of a box drops
  its share by layer (`TankGroup.share`) and the rest keeps the rest. Filled tanks don't stack; one holding nothing but
  air and water vapour (Baughn) drops plain and stacks, its air and vapour gone. Our thresholds for that: no liquid and
  no species but water and air, each under half a mB, and not over 1.1 atm, its air taken as at 20 C if an ambient's heat explains it (sealed at 1 atm it is at 1.24 in the Nether: `TankContents.atMild`) (a hot pressurised gas stays, as Baughn
  asked). A tank over its burst pressure as it breaks (the neighbours a box's burst blasts apart) vents and drops plain.
  Placing refuses past the build height, outside the world border and where the player may not build, before the node
  exists (it used to make a node with no block there and use up the item). A filled tank is no recipe ingredient (a component
  ingredient without `eln:tank_contents` in the Alloy Tank, steam cracker, heat exchanger and plant condenser recipes;
  the recipes are otherwise unchanged); the recipe book or JEI's "+" may still move a filled tank into the grid, which
  then gives no result (nothing is lost). Every way the block goes drops it (a player, an explosion, other mods'
  breakers: the node drops it as the block goes, the device blocks have no loot table data, so a breaker that collects
  `getDrops` finds it on the ground), but not a burst; pistons can't move it. Middle-click gives a plain tank. Tanks in worlds are unchanged
  until broken. `tank_item_*`.
- Tank Minecarts and the Tank Loading Station (Baughn 2026-11-25, todo #611): an Iron or Alloy Tank Minecart
  (`oil/TankCart`, one entity class, a type per tier) carries its tier's tank, same volume and burst rating. Crafted
  shapeless from a minecart and an empty tank (the component ingredient: a filled tank is no ingredient); broken, it
  drops a minecart and the tank item with its contents by the tank's rule (`TankDescriptor.dropStack`: plain if it
  holds what a fresh tank does or is over its burst pressure). Its contents are one fluid node the cart holds for its
  whole life, saved as the tank item saves them (persistence.md). It trades heat with the ambient where it stands
  (Ambient, read again when it moves to another block) through the tank's 1 W/K, docked or not (a placed tank
  does so in the fluid core's step, since 2026-12-24; towards a fixed 20 C before). Over its burst pressure it bursts through the tank's
  failure (`Failure.pressureVessel`; checked in its tick and, docked, after each fluid step): the explosion, the cart
  destroyed, only the minecart dropped (explosions off: it burns out). Removed for good any other way (broken, killed by
  a command, discarded) it drops its tank, as a chest minecart drops its contents. Jade shows its
  tank's lines; the item's tooltip is the tank item's (with contents, which only a command gives a cart item: only
  those and the pressure; else the tank's rating). The Tank Loading Station (`oil/TankStationBlock`, a rail, and
  `TankStationEntity`) has a flange on each side across the track, 4 px up and centred (a tank's low side port), drawing
  at the cart tank's bottom. A cart that has stood on it 5 ticks (under 0.05 blocks a tick) docks, and stays docked until it is off the station
  (no flicker while it is jostled: each dock and undock rebuilds the fluid world); one cart per station: the station puts its flanges on the
  cart's own node and joins the fluid world; nothing is copied, so leaving (rolling off, broken, unloaded with its
  chunk, the station broken or unloaded) can neither make nor lose fluid. A docked cart in an unloaded chunk is
  frozen with it (an entity; the station's ports go with it). The station is no node, so Stasis doesn't freeze a docked
  cart (accepted). Our choices: the station is a powered rail (vanilla's
  convention, not the brief's "when on, hold"): unpowered it brakes and holds the cart, so a bare station holds, and
  redstone releases it, pushing a stopped cart off the way it came in, or one placed there towards a rail beyond the
  station (vanilla would only launch it off a solid block);
  it powers along with powered rails beside it, and brakes any cart. Its output is a comparator's: 0 no cart, 1 a cart
  with no liquid, 2..14 by its liquid share, 15 at 90 % liquid or more (gas alone reads 1); no EA signal pins (it is a
  vanilla block; the Machine API's low level could add them). It is a vanilla block, not a node (a rail must be a
  `BaseRailBlock`): `FluidPlacement.portsAt` asks a block entity that is a `FluidPlacement.PortBlockEntity` for its
  flanges, so the pipe kit ends at them with or without a cart. Models: `TankCartParts` (the cart's tank is its
  display block, drawn by vanilla's minecart renderer as a chest minecart's chest). `tank_cart_*`.
- Crude is a mixture (Baughn 2026-11-10): `eln:crude_oil` stays a fluid (buckets, the pump's tank, other mods), but in a
  node it is heavy oil 35 / diesel 25 / gasoline 20 / residue 15 / natural gas 5 % by mass (the species JSON's "mixture";
  sulphur counts in the residue). Live, with its gas, only from the oil pump's sealed line; from a bucket or any
  capability it goes in dead ("the buckets don't have lids"), the four liquids renormalised; crude a save holds loads
  dead. A pumped crude line needs a purge valve (or a pipe taking its gas). Out of a node, a mixed liquid is named by its
  main species and taken whole (EaUnits.drainLayer), so a bucket can't distil a mix. The old column takes the cuts' mix as
  crude until it is a still. `fluid_crude_is_a_mixture`.
- Oil pump and tar sand separator on fluid nodes (Baughn 2026-11-10: PortBridge push becomes the device's pump): each
  one's tank is a vessel node, and a centrifugal pump in the core's solve sends it from the vessel's floor to a small
  outlet node behind the flange (free flow 200 mB/s of crude, shut-off at 6 bar, the old push's rate and head).
  - The pump's vessel is a sealed wellhead: the well's natural gas goes down the line through a check valve from its
    top (the casing gas), as live crude's gas went before. The separator's basin is open (tar sand's crude is dead):
    a float vent and a vacuum breaker, as the furnace's tank.
  - Each stops making when its vessel is full or its vessel or line is at the 6 bar head, so a dead-ended line stops
    at it instead of the well's gas pushing it on (`oil_pump_dead_end`).
  - Unpiped, the pump stands and the vessel's liquid goes into the block on the flange's face through its view
    (FluidExport), as the old push did; the pump's gas then leaves by a float vent to the air.
  - Their views name a liquid layer still in crude's proportions (80 % overlap, as the column's inlet) crude, so a
    bucket or another mod's pipe takes the pump's crude as crude (Baughn: buckets from the pump), though no one species
    of it is 90 %. Other devices' views keep the 90 % rule.
  `oil_pump_dead_end`, `oil_pump_legacy_tank`, `oil_separator_legacy_tank`.
- Industrial resin collector on a fluid node (2026-11-14, the first of the recipe machines whose private tanks become
  vessels): its tank is an open basin with the same outlet pump (200 mB/s of latex free, shut-off at 6 bar) to the
  flange on its top; latex goes in as it is tapped, not by the whole mB. Unpiped it still gives its latex to whatever
  takes fluid above it. It stops tapping when the basin holds 4000 mB or its line is at 6 bar (it had stopped only on
  a full tank, which a blocked line then filled). `resin_collector_taps`, `resin_collector_legacy_tank`.
- Carbon black burner on a fluid node (2026-11-14, `fluid/DeviceInlet`, the first inlet of the recipe machines): its
  tank is a fuel vessel that the line on its IN flange fills through a filling valve at its top, a check valve it
  opens by the room left under 90 % full (`Vessels.fillOpening`), so the vessel keeps a gas cap and never sees the
  line's pressure. It burns in `beforeFluidStep`, between the view's sync and show. Gameplay:
  - The inlet is passive: the line's pressure or head fills it. The old port pulled 200 mB/s from the whole run
    whatever its pressure. Cold residue (50 Pa s) barely flows without pressure; hot from the tower it does.
  - It takes whatever the line carries (the old port left a wrong fluid in the pipe). Its fuel is the lowest liquid
    layer whose main species is residue or heavy oil, or one still in crude's proportions, burnt whole: a residue
    layer with some diesel in it is residue. Water under it runs out of a drain at the floor (100 mB/s, lost: a
    still's stripping steam condenses in every cut, and nothing else gets it out from under oil). Any other liquid
    stays, and with no fuel over it Jade says what blocks the burner; the right fuel on top dilutes it until the
    layer burns, and breaking the burner empties it. Gas that comes down the line leaves by its float vent.
  `carbon_burner_water_drains`, `carbon_burner_wrong_oil`, `oil_on_pipes_carbon_burner_in`.
- 230V compressor's latex tanks on fluid nodes (2026-11-14): the IN tank is a vessel the line fills (as the carbon
  black burner's: passive, takes what the line carries, water drains, another liquid blocks it), the OUT tank an open
  basin with the outlet pump (200 mB/s free, shut-off at 6 bar), as the resin collector's. It presses dandelions only
  while the basin has room for 250 mB and its line is under 6 bar. A pressing's latex leaves the IN vessel at the next
  fluid step. `compressor_presses_latex`, `compressor_presses_dandelions`, `compressor_legacy_tanks`.
- Desulfuriser's tanks on fluid nodes (2026-11-14): the IN tank is a vessel the line fills (as the carbon black
  burner's: passive, breathing, water drains, a liquid it can't treat blocks it with a Jade line), the OUT tank a
  basin with the outlet pump. The treated cut is the feed layer's whole mix at its temperature: a diesel with a fifth
  of gasoline in it comes out as that (the old tanks held one fluid, and the port counted the layer as its main
  cut). So the old rule "the OUT tank must hold the same fluid or be empty" is gone: the basin takes any treated
  cut, and they mix there as in any vessel. Rate, power and Sulfur Dust are unchanged; the power is drawn per
  tick, the cut moves at the fluid step. `desulfuriser_closed_outlet`, `desulfuriser_legacy_tanks`,
  `desulfuriser_passes_mix`, `desulfuriser_water_drains`.
- Polymeriser's feed on a fluid node (2026-11-14): its feed tank is a sealed vessel the line fills through a filling
  valve (passive: the line's pressure fills it; butadiene stands in it as liquid under its own 2.4 bar). Switched
  on, the polymeriser draws the next Raw Rubber's 20 mB out of it: liquid first, then the gas, and with the gas
  everything else in it (the air a new line pushes ahead of the butadiene leaves that way; drawing butadiene alone
  left the air in and the feed out). It never draws the vessel under 1 atm, so the gas the vessel holds at 1 atm
  (about 8 mB as liquid) stays in it, and Jade counts what it can use. Water in it drains; another liquid stays
  and Jade names it. Rate, power and Soul Dust are unchanged. `polymeriser`, `polymeriser_vapour` (100 mB make 4
  Raw Rubber, was 5), `polymeriser_legacy_feed`, `oil_on_pipes_polymeriser_in`.
- Steam cracker's tanks on fluid nodes (2026-11-14): gasoline stands in a breathing vessel like the other liquid
  feeds (water in it drains). Steam is in a sealed vessel sized to hold the old tank's 4000 mB at 6 bar; the
  condensate drains, and switched on the cracker draws a second's steam (125 mB) ahead, with whatever else is in
  the vessel's gas, down to 1 atm and no further: the last 1 atm of steam (about 600 mB) stays in it, and "no
  steam" now means under 1 atm of it. Butadiene is made into a sealed vessel under its own pressure and leaves by
  a pump that keeps a sump (about 20 mB stay, 120 until 2026-12-22; on a film the pump drew gas, emptied the vessel
  and froze it).
  Natural gas is made into a sealed gas vessel and leaves by its own pressure through a check valve, to 6 bar.
  Neither product vents or leaves without a pipe: an outlet that is full stops the cracker as before. Rates,
  ratios and power are unchanged. `steam_cracker` (4000 mB of steam crack ~266 mB, was 320),
  `steam_cracker_legacy_tanks`, `oil_on_pipes_cracker_*`.
- Gas turbine's fuel on a fluid node (2026-11-14, `fluid/DeviceInlet`): its 16-bucket fuel tank is a sealed vessel
  behind its top flange, filled by the line's pressure or head through a filling valve (the old port pulled 2000
  mB/s out of the run whatever the pressure). It takes gasoline, diesel and heavy oil as liquids and natural gas as
  gas, through the one flange. Burning, it takes the vessel's gas first, the whole mix down to 1 atm (the fuel gas
  in it burns; the air a new line pushed ahead leaves through the burner, so a liquid under a low head fills the
  vessel once the turbine runs: at standstill the head only squeezes the air cap, which is enough to light), then
  the liquid fuel layer, every species in it by its share. Gameplay: fuel now counts at the species' real heating
  values, as the fuel heat furnace's (gasoline 44 MJ/kg = ~2200 J/mB, was 1743; diesel 43 MJ/kg = ~2440 J/mB, was
  2640; heavy oil 41 MJ/kg; natural gas unchanged at 50 MJ/kg), fuel gas under 1 atm can't be burnt (Jade says
  so), water in the vessel drains, and another liquid (crude, residue) stays and blocks it, named by Jade. Other
  mods' fuels that are not fluid species no longer go in. `gas_turbine_low_head_fuel`, `gas_turbine_legacy_tank`,
  `gas_turbine_real_gas`, `oil_on_pipes_turbine_fuel`.
- A vessel boiled dry no longer stalls its network (2026-11-14, `fluidcore` `WaterAir.pinned`, `MixFluid`): a
  vessel emptied under a steady heat ends at the 4000 K cap with more energy than its trace of gas holds there. The
  solver still told the network that its temperature followed its energy, so every Newton step was misled: most
  ticks ran out of sub-steps (16 of 200 random heated networks; one multi-fluid network took a second a tick). At
  the cap, or the 120 K floor, the temperature's slopes are now zero, and the multi-fluid solve answers at the bound
  without bisecting towards it. The random open-network tests (`openNetworksKeepTheBooks`) run again: they book heat
  over the time each step covered, and require that no step is cut short.
- Idle machines' fluid networks sleep (2026-11-14, `fluidcore` `Network`): a machine with a filling valve standing
  idle kept its little network awake for good, at about 0.03 ms a step each. Two causes. A check valve's stream was a
  bare softplus, which passes a little forward at balance and an exponential tail below it, so the dead-end stub
  behind a shut filling valve drained through it, slower and slower, for over an hour: a check valve now passes
  nothing at or under balance, exactly, and opens smoothly above it (`Network.checkSp`; far above, it is the pipe's
  conductance about 18 Pa late, 1.8 mm of water: a cracking pressure). And a sleeping network woke when any input
  differed in a single bit, so a device that sets its valve from its vessel's state woke it every 5 s by a rounding:
  inputs now count as changed past 1e-9 of themselves (`Network.changedInput`). The comparison now also covers every
  field a step reads: the old hash left out a pump's speed and a turbine's throttle, so in the core a network asleep
  round a stopped pump slept on when the pump started (`PoolSleepTest.pumpStartingWakesIt`). `idle_inlets_sleep`,
  `PoolSleepTest`, `FluxShapeTest`. The same for the other one-way laws: a pump past its shut-off head, a regulator
  past its set point and a turbine's nozzle with no drop across it pass nothing, exactly (`Network.checkGate`,
  `checkRoot`; an open turbine at standstill passed steam with no pressure drop, and pumped its inlet under its
  exhaust). Far above the band each is its old law about 20-30 Pa late. `PoolSleepTest.shutDevicesSleep`,
  `FluxShapeTest.shutOffShapes`. `/elnlab fluidstats` says for each
  network how much of the time it slept, how often an input woke it and which one ("node 1 m[2]", "edge 0 speed"),
  and how often its core was rebuilt. A machine that makes or uses fluid every tick (a resin collector dripping)
  stays awake with no solves: its contents are an input.
- Open pipes mix at rest (2026-11-14, `fluidcore` `Network`): a plain pipe carries two smooth streams whose difference is
  exactly g·Δp, so at balance each still carries g·S·ln 2 (S the 10 Pa band): the contents of two joined vessels mix
  slowly, as they would through an open pipe (about 6 mg/s of gas through a machine port). Anything meant to be shut
  at rest is a one-way edge, which passes nothing at or under balance: machine vents are a gas-out and an air-in pair.
  A plain edge to the atmosphere airs a vessel out (`FluidCoreTest.communicatingVesselsLevelOut` uses the pair).
- Flare stack on a fluid node: its 4-bucket tank is a fluid node behind its front flange (half way up; buckets put
  any species in). Its tip is a gas-only relief vent inside the fluid step, holding the vessel a few hundred Pa over the air,
  each species by its share: natural gas and oil vapours burn, steam and air just go up, so a flare burns all the gas
  a pipe brings (the 1.12 tank took 250 mB/s of anything and backed up). Liquids still burn at up to 250 mB/s, between
  steps, the bottom layer whole; water boils away. The tip's float shuts it as the liquid nears the top, and a vacuum
  breaker lets air in as liquid burns down. (The tip let the gas out between steps until 2026-12-05: beside a plant
  stepped in the background it read a pressure a step old and vented in pulses every other step, which cost the
  plant's solver its whole iteration limit on those steps and held its furnaces' flues near their choke.)
  What goes up it without burning shows as what it is (`anim.Plume`): water as steam, a furnace's flue gas as smoke
  (Baughn 2026-11-13; it showed nothing, having no fluid to name it by).
  `oil_flare_live_gas`, `oil_flare_flue`, `oil_flare_legacy_tank`, `oil_flare_full`.
- New in 26.x: the Chimneys, brick and steel (`oil/ChimneyElement`, Baughn 2026-11-27: "pipe it to a flare stack" was a silly way to get
  rid of flue gas). Flue gas piped to its front flange, or rising from a furnace's flue under it, leaves up its stack in
  the fluid step: a gas-only vent to the air as wide as a furnace's own stack, helped along by
  the stack draught (`Vent.boost`), g H (rho_air - rho_gas): H its height with the sections on it,
  the gas its vessel's. So a tall stack over hot flue gas pulls the flue below the air's pressure (10 blocks over a
  furnace: about 80 Pa of draught, 20 % more natural-draught air) and a cold one pulls nothing. Air comes down it, by a
  check valve in the same step, once its foot is 15 Pa under the pull. Liquid never goes up it: the purge valve's float
  (Baughn: oil just doesn't escape). Smoke from the crown. GameTests `chimney_draught_by_height`, `chimney_stacks`,
  `chimney_liquid_stays`, `chimney_on_a_furnace`, `chimney_big_fire`.
- Fuel heat furnace on a fluid node (Baughn 2026-11-10: "mixed on the machines"; real numbers): its 2-bucket tank is a
  fluid node (flange 4 px up on its front; buckets put any species' liquid in). Its breather on top is two vents: gas
  out (gas only, its float shut once the liquid nears the top) and air in (a vacuum breaker), each opening only past
  300 Pa, so live crude's gas leaves and air comes in as it burns, but a standing tank doesn't breathe its fuel away
  and a full one spills nothing (an open vent lost ~44 mB of gasoline an hour idle and spilled ~4 buckets when filled
  from a pressurised tank). `fuel_furnace_idle_breather`, `fuel_furnace_overfill`. The burner draws the bottom liquid layer whole and gets each species' `heating_value` (J/kg, new
  in the species JSON: gasoline 44, diesel 43, heavy oil 41, residue 40, natural gas 50 MJ/kg) times
  `heatFurnaceFuelFactor`, so a mix burns as the mix. Gasoline gives ~32 % more than the 1.12 table (a unit slip there);
  the others within 5 %. Coking follows the coking index of what burns (each species' `coking`, new in the species JSON:
  residue 1, heavy oil 0.15, diesel 0.01, light cuts 0) against `COKE_BALANCE` 0.05, a plausible refinery's fuel
  (Baughn 2026-11-11): over it the burner cokes, scaled so dead crude cokes as before (residue ~6x faster, heavy oil
  ~0.6x); under it the burner clears as it burns ("the ash gets pulled out with the smoke eventually"). Water at
  a burning burner drowns it (Baughn 2026-11-11): a flash of steam up its stack (into its flue pipe if any), the fire
  out; it won't light while water is at the burner, but does by itself once drained (buckets take the top layer, or its
  flange): its switch stays as set (Baughn 2026-12-25). A film the burner can boil (`FILM_S`, a second of its rating)
  doesn't drown it but boils off at the flame's cost (12 mg from wet fuel used to put it out;
  `fuel_furnace_wet_fuel`). Other mods' fuels with no species no longer go in (none
  on Incognito). `fuel_furnace_mixed_fuel`, `fuel_furnace_coke_balance`, `fuel_furnace_water_drowns_fire`,
  `fuel_furnace_legacy_tank`.
- Fuel heat furnace under pressure (Baughn 2026-11-11, todo #399/#400; the pressure-fed burner is superseded by the
  combustion chamber, todo #504, below; the relief, burst and gas rules stand): its burner is pressure-fed: over the breather's
  300 Pa its tank's gauge pressure feeds it 1 + gauge / 1 bar times its setting (an air or gas line on its one flange
  pressurises the tank against its small breather; 1 bar doubles it; past its rating it overheats as before). Its
  breather gained a relief valve (opens at 3 bar, as large as its flange), and past 6 bar gauge the tank bursts
  (Failure.pressureVessel): a 20 bar line outruns the relief. No fire rule: the pressure bursts it. Fuel gas in its
  head space (natural gas, not a liquid fuel's vapour) burns first, as far as the flame takes it; fuel gas escaping by
  its vents over 0.05 g/s (averaged over 2 s) with the fire lit sets the blocks around it alight (an ad-hoc rule while
  rooms and spills aren't tracked). Jade shows the overfiring and the venting. A pump-fed furnace now overfires by its
  line's pressure unless the line is regulated. GameTests `fuel_furnace_forced_air`, `_relief`, `_burst`, `_gas_first`,
  `_gas_fire`.
- Fuel heat furnace's combustion air and the 230V Air Blower (`eln:transparent_node@5396`, new; todo #471, Baughn
  2026-11-15; the air register and the tank-fed air are superseded by the combustion chamber, todo #504, below; the
  blower and the breathing vent stand). Pressure-fed, the burner now takes its combustion air out of its tank, 0.4 kg per MJ of fire (any
  hydrocarbon's ~3 MJ per kg of air, 20 % excess), through an air register metered to that rate inside the fluid solve;
  at or under the breather's deadband (natural draught) it draws the room's air as before and nothing changed. The
  breather's float vent is a breathing vent now, 200 x narrower than its vacuum breaker (it was a ~2 cm hole: 146 g/s
  of air at 1.5 bar, 20 x the combustion air, and that hot air carried oil vapour out: 15 % more oil for 2 % less
  fire); it passes under 1 g/s at 1.4 bar, and a gas main still escapes through it (1 g/s) and sets the fire. Relief
  (3 bar) and burst (6 bar) unchanged. The Air Blower: an electric centrifugal blower (230 V on its front, a speed
  signal on its back setting its pressure with the speed's square) blowing air from around it into the pipe on its
  right flank; 1.8 bar shut-off, 0.04 m^3/s free flow, power = flow x rise / 0.9 + 20 W idling. One feeds two Big
  burners: at full speed ~1.5 bar, 20 g/s, 2.8 kW; at 55 % ~0.45 bar, 11 g/s, 0.47 kW. Measured on one Boiler, two Big
  burners and an HP turbine (2.71 kW electric by natural draught): 7.58 kW electric - 2.77 kW = 4.81 kW net, or
  4.18 - 0.47 = 3.71 kW net slowed; the 16 kW plant with four blowers 15.77 - 5.05 = 10.72 kW net. Its own CAD model
  (AirBlower) and icon; placeholder recipe. GameTests `air_blower_blocked_outlet_stalls`,
  `hp_plant_furnace_fired_blowers`, `hp_plant_midgame_one_blower`, `_low`, `hp_plant_full_blowers_16kw`.
- A coal oven's (stone heat furnace's) piped flue takes its smoke only up to 0.5 bar over the air (`Flue.PLAIN_CHOKED_PA`;
  Baughn 2026-12-04, "C"); past that it vents at the oven, as a flue choked at 3 bar did before. Coal ovens sharing a
  flue with a fuel heat furnace pushed it to 3 bar, over the Air Blower's head, and starved the furnace (lashtear's turbine
  hall). A fuel furnace's own chamber still chokes at 3 bar. GameTest `heat_furnace_flue_choke`.
- Fuel heat furnace as a combustion chamber (todo #504/#503; Baughn 2026-11-17: the burner must feel its exhaust's
  back-pressure for the Air Blower to be realistic; flanges on the sides or back, not the front). Its flue's node is
  now its firebox: air comes in by natural draught (a tiny gas pump from the room, 1 x the air of the burner's setting
  at 0.4 kg/MJ, nothing against 150 Pa) or, through the new air port on its back (y 8, z 8 px, above the thermal pad; y 6 until #520),
  by its windbox and damper (a check valve, an orifice opening with the setting, sized so 1.4 bar across it passes
  2.5 x the air of the big burner's full setting); a pipe on the air port shuts the draught entirely (Baughn
  2026-11-17: "a blower would normally require shutting draught entirely"). The fire is its setting x
  min(2.5, air in / air needed), the air measured over the last fluid step. The combustion is a sink of the air burnt
  and a source of eln:flue_gas (that air plus the fuel), its heat what the sink took plus 35 % of the flame (mass and
  smoke heat kept: what leaves carries 35 % of the flame over the air; smoke ~1100 K, was 573 K at 3 x the mass). Unpiped, a
  wide stack vent keeps the firebox within a Pa of the air; piped, the pipe's back-pressure throttles the air (a
  dead-ended flue puts the fire out, the firebox stalls at the blower's head). Natural draught can't push through an
  iron pipe: one block of it to the open air fires a natural-draught furnace 0.02 x (0.25 x at a 2000 Pa draught), one
  block of large pipe 0.71 x (GameTests `fuel_furnace_draught_*`, measured, not pinned). The tank's
  pressure no longer overfires it (the old 1 + gauge / 1 bar and the air register are gone): a gas main on the fuel
  flange burns at the setting. The fuel flange moved to the top beside the flue (x 13, z 8 px; Baughn 2026-11-17: "on
  top is fine"): pipes on the front of furnaces built before are no longer connected. Both flanges have their names
  printed on their faces, AIR and FUEL, small enough to read only up close (todo #506). Piped plants put a thermal
  cable between furnace and boiler (Baughn: "piped plants would normally use thermal cables"). The Air Blower's
  output per watt is a multiplier, `AirBlowerDescriptor.OUTPUT_PER_WATT` (the work it draws is divided by it; its air
  unchanged), 2 pending Baughn. Drowning flashes its steam into the firebox over ~1 s.
  Saves: new key `windbox` (old saves: empty at 1 atm). Two Big burners can no longer fire a Boiler past its limit
  (`hp_plant_boiler_limit_over` now holds). GameTests `fuel_furnace_natural_draught`, `_flue_back_pressure`,
  `_blower_speed`, `_drown_flue`, `_air_port_abuse`, `_port_spots`.
- Pipe Mixer (`eln:transparent_node@5308`, new; Baughn 2026-11-11): a signal-controlled pipe T that works as two
  steerable check valves, not molar valves. Inlet A on its left flank, B on its right, the outlet out of its back, all
  4 px up; a signal on its front opens A by s and B by 1 - s (no signal: half each). Each inlet is a check valve with a
  port's conductance; the mix follows the pressures on its inlets and outlet, so a set mix takes pressure math or
  feedback from the outlet's contents (Jade shows both inlets' flows and the outlet's composition). Model
  `mods.eln.cad.models.PipeMixer`, icon drawn in tools/icons/shaft. GameTests `pipe_mixer_a_only`, `_b_only`, `_half`,
  `_b_stronger`, `_no_backflow`.
- Fuel heat furnace inertia from thermal mass (Baughn 2026-11-11, 30 s): its flame follows the setting at once (it
  still takes `oilLightSeconds` to light; the `oilLagSeconds` config is gone) and heats its burner, a lumped mass of
  0.3 J/K per W of rating plus the fuel in its tank (2000 J/(kg K)), which passes the heat on through G = rating /
  100 K: tau = 30 s with an empty tank, ~35 s for a small burner on a full one. Fuel is drawn and coking counted by
  the flame; heat given, smoke and Jade's power by the burner. Water at the burner quenches it. GameTest
  `fuel_furnace_inertia`.
- Fuel heat furnace thermostat allows for the heat still in its burner (Baughn 2026-11-14): a regulator in its slot
  cut the flame when the furnace reached its setting, and the burner's stored heat then took an unloaded one 230
  degrees further (set to 700 it burnt out). The regulator now goes by the furnace's temperature plus its rate of
  change times the burner's lag, which is the temperature it would have were the flame's heat given at once: the
  furnace comes up to its setting with the burner's lag (95 % in ~1.5 min) and stays under it, and reacts to a load
  as before. With it: a burner still giving 1 % of its rating relights in 0.25 s instead of `oilLightSeconds`
  (`Fire.hot`; the lighting time held a cycling thermostat 40-110 degrees low), and an on/off regulator keeps its
  last command between its thresholds (1.12 handed the furnace to the manual setting there) and through a save.
  GameTest `fuel_furnace_thermostat`, `FireTest.aHotBurnerCatchesAtOnce`.
- Fuel burners are 2, 5 and 10 kW (were 5, 10 and 25: sized for natural draft, Baughn 2026-11-11, so forced air means
  something) and made of alloy plates instead of stone combustion chambers.
- Natural gas (and syngas) at real heating values (Baughn 2026-11-11: "we'll make the gas numbers real"): 1.12
  multiplied gases by 1000 ("Minecraft gases are heavily pressurized"). Now a mB of natural gas is what a fluid node
  holds as gas, 1e-6 kg x M/M_water, times methane's 50 MJ/kg: ~44 J/mB, 1/55 of before. The gas turbine burns
  ~0.5 g/s (~560 mB/s) at 7 kW; its fuel flange takes up to 2000 mB/s (was 200) to keep up. Burning associated gas is
  a small efficiency gain, not a power source. `gas_turbine_real_gas`.
- Pipe Purge Valve (Baughn 2026-11-10: "a valve that lets out only gas, never liquid ... it goes by phase, not species;
  it'll let out steam"): a safety valve with a float (shapeless: safety valve + bowl; blue cap). It vents the gas of the
  run under it to the air above its set pressure (1.1 bar to start, the safety valve's slider), shuts as the liquid
  reaches its outlet, and lets nothing back in (a gas-only, one-way vent: `Network.Edge.gasOnly`).
  `pipe_purge_valve_bleeds_the_gas`, `pipe_purge_valve_keeps_the_liquid`.
- Pipe Breather Valve (refinery M2, Baughn 2026-11-24: a third item on the safety valve's part): a purge valve's float
  out and a vacuum breaker in, at the air's pressure +-300 Pa (as FlareStackElement's tip was before 2026-12-05), no setting, no whistle or
  jet (shapeless: purge valve + iron bars; green cap). A still's receiver fills and drains at 1 atm behind it; a purge
  valve there pulls the still under vacuum and holds the product in the condenser. Natural gas leaves through it too
  (Baughn: "a good way to lose natural gas"; the tooltip says to pipe it to a flare or a gas tank). Fit it on top of a
  pipe or a tank stub: on a side it draws half way up, and liquid there shuts it. Saves: the part's `"breather"` flag
  (absent on safety and purge valves, which save as before). `pipe_breather_valve_fills`, `_keeps_liquid`,
  `_pulls_air`, `_saves`.
- A valve clicked on a tank's top builds its stub (Baughn 2026-11-28, "C4: A"; Lashtear 2026-11-28: "Breathers don't
  fit on tanks, only pipes", and the stub to hold one "is very hard to place": it took scaffolding, a pipe route having
  no face to end on over a tank). A safety, purge or breather valve clicked on the top of a tank stands half a block of
  pipe on its free top port, in the block above, with the valve on the pipe's end, outlet up (a click on a tank's side
  only said to click its top, until valves fit any flange, below). The pipe is the tank's kind, iron for the Iron Tank and alloy for the Alloy Tank (an
  iron stub would burst at an Alloy Tank's pressure), taken from a pipe kit of it in the inventory or in a Toolbag
  there (not free: without one it says "needs half a block of alloy pipe from a pipe kit in your inventory"), and drops
  as a kit when the stub is broken. A safety valve there starts at the tank's rating if that is under the pipe's
  default; a tank already over the pipe's working pressure is refused. The same valves now also fit on the upper end
  of any pipe that ends inside its block pointing up (clicked at its end); before, an end said "the pipe turns
  there". On an end the valve draws at the top of the run, as a top outlet does. No tank-native breather and no new
  part: it is the safety valve's part with an `"end"` flag (a new saved key, absent on every older valve, which load
  as before). `valve_on_tank_*`, `pipe_breather_valve_on_tank_*`, `pipe_purge_valve_on_tank_*`.
- Safety, purge and breather valves fit on any device's flange, as pipe sensors do (Baughn 2026-12-20: "one flange
  rule, nothing existing breaks"; before, a valve on a device that wasn't a tank said "must fit on a pipe, or on a
  tank's top", and on a tank's side "click the tank's top to fit it on a stub"). The click takes the flange nearest it (`PipePlacer.portNear`) and lays the valve's
  half-block stub of normal-size pipe out of it: a tank's own pipe kind, else the first of iron, alloy and large alloy
  carried that holds the flange's pressure (`FlangeStub.tierFor`). On a top flange the valve stands on the stub's end
  as on a tank's top before (unchanged there); on a side or lower flange it sits on the stub's side 4 voxels out, its
  outlet toward the player if it has room. A block with no flange there says "must fit on a pipe, or on a device's
  flange". A safety valve on a tank starts at the tank's rating if that is lower; on any other device it starts at
  the stub pipe's default (iron 10 bar), as devices have no common rating to read, so set its slider under the
  device's own relief or burst pressure (a Fuel Heat Furnace bursts at 6 bar). No save change.
  `safety_valve_on_a_devices_flange`.
- Tanks need no floor (Baughn 2026-11-10): a tank, lone or a box, stays when the block under it goes, so a pipe can
  run to its underside port (it used to break). `tank_stands_without_a_floor`.
- Tank sight glass (Baughn 2026-11-03: "a viewglass"): a 3 px window in brass on the tank's front (was a 1.5 px slit
  in a texture half pale), the water in blue to its level and, when the vessel's gas is mostly steam, steam above it
  (else the dark of an empty glass: air). A box draws one glass on its front, the box's height but its own width.
  Tanks originally held only water, steam and air; EA pipes and tanks now carry multi-fluid oil/hydrocarbon species as well (`docs/content.md`). The render
  reads the fill, a steam flag and the liquid's layers with their colours (`SightGlass`; published when any changes); a lone
  liquid has its own colour too (diesel alone was drawn blue as water, 2026-12-26). `tank_sight_glass`.
- Oil outlets (Baughn 2026-11-03: "the oil separator lacks a pipe output"): the tar sand separator pushes its crude out
  of the outlet pipe drawn on its back, and the oil pump out of its discharge flange (its right), up to 200 mB/s into
  whatever block there takes fluid (`fluid/FluidExport`). At that milestone EA pipes did not yet carry oil, so the outlet
  fed other mods' pipes or the next device directly; EA pipes now carry oil/hydrocarbon species through `PortBridge`
  flanges, with `FluidExport` remaining the fallback when no EA pipe is attached. `oil_separator_outlet`,
  `oil_pump_discharge`.
- Tar sand separator basin (Baughn 2026-11-03): the trough is drawn open, its oil rising from the floor to the froth
  line as its crude tank fills (the fill is published after the machine's own data). `oil_separator_basin`.
- Pipe sizes (Baughn 2026-10-29): iron and alloy pipes drawn at a quarter of their old 4 and 6 voxels (1 and 1.5) and
  taking 2 voxels on the grid (occupancy, hitbox, routing; even, so centred on the lattice; their physics unchanged);
  the Large Alloy Pipe (tier 2) drawn and taking 6, 16 x the alloy's inner area (Baughn): volume 16 x, conductance
  32 x (d^2.5, turbulent; the network's linear form would give d^4), 40 / 120 bar. Fittings sized from the pipe's grid width;
  ones saved before (their "at" arrays held 4 or 6, no "g" key) load at 2. LP turbine, HP exhaust, plant condenser
  and tank ports take a large pipe (PipePart.LARGE_END_K). Kit: 8 alloy plates in a ring (until 2026-12-05: since then
  an alloy kit set to XL light, PipeSpec.LARGE_ALLOY; the ring recipe is gone; since 2026-12-06 alloy kits come only
  from the 230V Pipe Bender). `PipeSizeCases`,
  `shaft_plant_large_crossover_full_flow` (42 g/s, HP 13.7 + LP 15.0 kW on one shaft, 33 m/s in the crossover).
- Shaft redo, part 4 (Baughn 2026-10-29). Gas Turbine (same id, GasTurbineElement): fuel (FuelRegistry's gasoline,
  gas and diesel lists, by energy per mB: e.g. gasoline 1.74 kJ/mB, diesel 2.64, natural gas 2.43) from a 16-bucket tank
  by any pipe or capability; an open cycle, 28 % of the fuel's heat onto the shaft at rated speed, none under half speed
  (it must be spun up: a Shaft Motor); 10 kW; H 1 s, fuel valve 0.3 s; governor/trip/windage as the steam turbines, a
  signal on its front sets the valve by hand; the rest of the heat leaves as air at 500 C out of its back (a large
  pipe's port) or vents. Counterflow Heat Exchanger (transparent_node@5304): blocks stack 2 x 2 across and up to 8 long along their
  fronts into one exchanger (HeatExchangerGroup, as tank boxes: merge, split on break, shares saved per block), 50 W/K
  a 2 x 2 slice (Baughn 2026-10-29), 1 B a side a block (Baughn 2026-11-15; it was 8 L, 113 B, 14 x a boiler, and an
  economizer soaked up minutes of feed); a lone block or any other shape is a quarter slice (12.5 W/K). At 1 B its slices'
  ports are a large pipe's end times slice volume over 1 L, its joints a tenth of that, and a side has at least 30 mL a
  slice (a lone block 2 slices, a stack 8): with the old conductances on 8.8 mL slices the fluid core crawled at 257
  sub-steps a step, and with joints as wide as its ports it crawled whenever water circulated through it (2026-11-16;
  softer, they also mix the slices less: counterflow reaches its ideal; a gas stream drops more, ~4 kPa over a 2 x 2 x 4
  stack's joints for 44 g/s of 2.4 bar steam). Saves
  without its "sideV" key (8 L) load at the state they had at 1 B; the rest is vented, logged, kept in "ventAW"/"ventBW"
  and shown in Jade ("Resized"): spilled into a closed plant it would drown a boiler or flood a hotwell.
  `HeatExchangerCases` (feed heater, cooler, wrong uses, old save).
  Effectiveness-NTU for counterflow from last step's inflows (a boiling or condensing side, steam nearly all of its
  pressure, takes any heat at saturation); ports on the two end faces, A at their centres, B up high: A in at the back
  end, B in at the front. Separate jobs (economizer, steam raiser, reheat) are separate exchangers piped in series.
  `GasPlantCases`.
- Shaft redo, art pass (Baughn 2026-10-29). The HP/LP Steam Turbine, Gas Turbine, both Generators, Shaft Motor,
  Joint, Joint Hub, Flywheel, Tachometer, Plant Steam Condenser and Heat Exchanger have their own models
  (docs/models/shaft.md) instead of the 1.12 Turbine/Generator/GasTurbine/... ones: one shaft line for all, a
  half coupling at each shaft face, rotor/valve/needle parts that move. Hitboxes: a model may carry NAME.hitbox beside its
  OBJ; a descriptor that returns it from `modelHitbox()` (`ModelHitbox`) gets that outline and collision turned with
  the block's front (read from the block entity), instead of its collision boxes (`shaft_hitbox_per_facing`).
  Every single-block device with a cad model is now outlined from its solids (NAME.outline, Baughn's option B with
  fill 0.6, N 8: a few boxes on the model's own edges, no cell-sized overshoot or noise; small far pieces left out) and
  collides with those boxes snapped out to 2 px with gaps closed (docs/cad.md; `hitbox_outline_from_solids`).
  Sounds: turbines play rotor tones, steam hiss or the new gas_turbine_roar, and an overspeed_whistle over 105 %; the
  LP's wet-steam knock (steam_knock) and the inline pump's cavitation (pump_cavitation) replace the vanilla anvil and
  grindstone. Jade's first line on turbines, the gas turbine and the plant condenser says why it isn't working.
- Placement of the shaft and steam machines (Baughn 2026-10-31, replacing the 2026-10-29 rule): shaft parts and the
  steam and fluid machines are placed facing the player (a shaft part's shaft runs across the view), and placing one
  never turns its neighbours. The wrench key with a click turns a shaft part, turbine, gas turbine, plant condenser, lone
  tank, lone heat exchanger, 50V/200V steam turbine or steam condenser a quarter turn; its shaft re-couples keeping its speed, its ports follow
  (`TransparentNodeElement.wrenchTurn`, `FluidPlacement.turn`). Tanks and exchangers in a box or stack don't turn. Before,
  placing turned the device and its neighbours to meet the most ports, and nothing turned them back.
  `machines_face_the_player_and_the_wrench_turns_them`.
- Toolbag (new, Baughn 2026-11-18, todos #510/#517; `node/voxel/ToolbagItem`): a bag of 15 cable and pipe kits (and a
  shears slot for the cutting to come) that lays routes as a kit does, the kind taken from the cable clicked or chosen
  on a radial (voltage or pipe, cross-section, colour). Recipe: leather round a chest, an iron ingot on top (a default
  pending Baughn). docs/voxel-cables.md, Toolbag.
- Battery Belt (new, Baughn 2026-10-27; `item/belt`, first shipped in Stasis Delvers, which aliases its old id
  `stasisdelvers:battery_belt` to this one): a Curios belt (optional dependency) with four pockets for EA portable
  batteries/condensators and `#eln:battery_belt_items`; right-click opens them, sneak-right-click wears it. An EA item
  battery standing for its contents (charged whole; gives only from what can discharge). Worn, it joins the player's
  item energy (ItemEnergyInventoryProcess) and shows a HUD bar (client BeltHud; `BatteryBeltItem.hudAbove` for a mod's bar
  above it). The bar is the bike's battery bar (`EaGauge.chargeBar`, todo #555): green over half, amber, red at a fifth. `battery_belt_pockets_and_charge`.
- DC-DC converter (Baughn 2026-10-27): connects to nothing (no masks, no loads) unless both winding slots and the core
  slot are filled (1.12 kept its sides connected through high-impedance loads); its screen frames the primary slot green
  and the secondary yellow, as the model's marks. `wp10a_transformer_connects_only_when_complete`.
- Safety valve (Baughn 2026-10-27): its set pressure on a screen with a slider (1.5-150 bar, log scale; the
  empty-hand right-click opens it, it no longer steps presets), and it acts on the pressure averaged over 2 s, wide
  open 10% over its setting (was the instant pressure and 5%: a boiler's tick-to-tick jitter made it pulse shut/open).
  `fluid_safety_valve_*`.
- Pipe Pressure Sensor and Pipe Temperature Sensor (new, Baughn 2026-10-27; `PipeSensorPart`): fitted on a straight pipe
  like the safety valve, one per block; the run's absolute pressure or temperature as 0-5 V on every signal cable in the
  block (since 2026-11-28 the nearest one; since the fitting pins, its pin's: below) (full scale stepped by an empty-hand right-click: 2-100 bar, 100-500 C); the dial goes green to red.
  `pipe_pressure_and_temperature_sensors`.
- Pipe sensors back on the pipe (plan #653 step 2; Baughn 2026-11-28/29): with real pins (a cable reaches a pin in
  mid-air, up to 2.5 blocks from a floor or wall), the reason for the devices below is gone. The three pipe sensor items
  fit a sensor on a pipe again, where the line of sight meets it, its pin turned toward a surface a cable can come
  from; several to a block (Q6). The block-face devices are retired, option b: no longer placed, those placed keep
  working, and a broken one drops the item, which now fits on a pipe. `pipe_sensor_fits_on_pipe_*`,
  `pipe_sensors_several_in_one_block`, `pipe_sensor_reads_as_the_device_*`. The devices' own items fit a sensor on a pipe
  too. A mined pipe now takes its fittings (sensors, safety-type valves, a valve it is a half of), each dropping its item;
  before, they were left floating (`pipe_mined_takes_its_fittings_*`).
- Pipe sensors as devices (Baughn 2026-11-02, retired 2026-11-29 above: fitted on a pipe the sensor ended up in mid-air,
  where signal cables can't go): the three pipe sensor items placed a small device (`sixnode/pipetransmitter`, hidden six-node ids
  `6402`-`6404` beside the probes) anywhere on a floor, wall or ceiling of a voxel block, its centre on the pipe
  routers' 4-voxel lattice. It has a pale signal pin on its front and a pipe port 4 voxels over its centre; a pipe kit
  route starts or ends at the port when the device is clicked (`PipePlacer.devicePort`), and the pipe ends capped
  there. It reads the run of the pipe through or ending at its port, same modes and output as before; a right-click opens
  its screen: the reading and a full-scale slider (Baughn 2026-11-27; 2-100 bar, 50-500 C, 1-100 % wet), where an
  empty-hand right-click stepped through a few; without a pipe it says "not connected to a pipe" and gives 0 V. It holds no fluid, so the fluid
  sim is unchanged; breaking it drops the sensor item and leaves the pipe (the player's own, paid for from the kit).
  Chosen over a stub the device would lay and own: a free stub dropped a pipe kit when mined (free pipe each place and
  break), had to reach a block face with free space to start a route, and lost its identity once a route joined it.
  Wears the Voltage Probe's model with a drawn iron stem up to the port. The items no longer fit a sensor on a pipe;
  sensors already fitted keep working. After the first client check: refused where it would touch a pipe, the device
  wins the crosshair over the pipe end at its port, a second route to a piped port is refused, each kind carries a
  coloured plate with a letter (P, T, Q), Jade's headline is reading, volts and full scale, and its own items are out of
  JEI. `pipe_transmitter_*`.
- Lead-acid battery curve (Baughn 2026-11-22: "a more accurate lead-acid voltage curve ... float/absorption
  included"; `BatteryProcess.LEAD_ACID`): per 2 V cell 1.95 V at 10 % to 2.12 V at 92 %, rising to 2.40 V at full (a
  48 V battery: 48 V near 34 %, float 54 V settles at 97 %, absorption 57.6 V fills it). 1.12 kept storing charge past
  full until the EMF reached 1.3 x nominal and the battery was destroyed; now charge past full gasses, as heat, and only
  1.4 x nominal across the terminals burns it at once; a held voltage over absorption drives a small gassing current
  (an overpotential that builds and decays, `BatteryProcess.GAS_R`), so it warms and burns only over ~65 V. The overvoltage chip stops charging at full; the single-use
  battery keeps 1.12's curve; the never-applied IMax is gone. `BatteryCurveCases`.
- Battery protection chips (Baughn 2026-10-27, after a protected, nearly empty battery burnt on a 50 V bus): the
  overheating chip is a charge limiter, run every electrical step (BatteryInventoryProcess.Step): charging held to the
  rated current (electricalStdI) by the cut switch's resistance, tapering to none as it nears the cut; the cut is at
  ~56 C and reconnects at ~45 C (1.12: on/off every 0.05 s with 1.6 K hysteresis, so an empty battery's inrush heated
  it past its limit before the check). The overvoltage chip adds a low-voltage disconnect (no discharge under 10%,
  charging still goes in, back over 15%; by energy, the share the battery's screen shows). Jade shows what the protection does. `battery_protection_*`.
- Battery chargers take power on any edge (Baughn 2026-10-27; 1.12: the front edge only, so a voxel cable along another
  edge gave nothing). `wp9a_power_socket_battery_charger`.
- Signal processor `daytime` is the time of day (Utils.dayFraction: clock mod 24000 / 23999); 1.12 divided the total
  clock time, so after the first day it only grew and `daytime>0.5` stayed true. `wp9c_signal_processor`.
- Plates in EA recipes (Baughn 2026-10-27): crafting recipes and pipe kits take `eln:high_quality_plates/<metal>`
  (OreDictTags.recipeTag), which holds EA's own plates, instead of `c:plates/<metal>` or the exact item; a modpack can
  add plates to it. EA's plates say so in their tooltip. `recipes_take_high_quality_plates`. Exception: the 48V Compact
  Steam Turbine takes any `c:plates/copper`, so the bootstrap generator can be made by hand in packs with hammers
  (Baughn 1573669111920066631).
- 48V Compact Steam Turbine (new, Baughn 2026-10-27: the bootstrap option, eln:transparent_node@5284): heat on its left
  flank, water by bucket / top flange (float valve) / capability, 50 V front and back, no settings. 10% of the heat
  (Baughn) up to 300 W, so a stone heat furnace with 4 chambers runs it at full; governor from 105 to 140 C, bypass to
  its built-in condenser over 150 C (3.5 kW, costs fuel), safety valve over 180 C (costs water); 3% makeup water.
  Dry it stops without failing. Shorted (at its current limit under 12 V: a Ground Cable on its line) its state says so,
  not "short of heat" (AdventurAgent's handbook replay, 2026-11-21). `compact_turbine_*`.
- Pipe Control Valve (signal 0-5 V on its actuator's top) and Pipe Throttle Valve (slider screen), kinds of ValvePart
  (Baughn 2026-10-26). `pipe_throttle_and_control_valves`.
- Signal pins on pipe fittings (plan #653, step 1; Baughn 2026-11-28/29): a control or pressure valve's input and a
  fitted pipe sensor's output are a real pin on the fitting's head (the actuator, dome or dial), pointing out along it;
  the head turns about the pipe and carries the pin (Q1: P2). It links as a device's pin does, to every signal cable
  taking the voxel past its tip (Q4); a cable elsewhere in the block no longer drives it (it was the nearest signal
  cable in the block, before that every one). A new valve points its head toward the player first (`Facing.tier`), then by
  cable reach, using down only as the tie-breaker (`VoxelNode.headFor`; Q2 originally tried down first); the wrench turns
  it, and a handwheel valve's head (Q9). A cable reaches the pin along its line only. The air limit originally allowed
  40-voxel spans to or from a pin (no point more than 20 from a support, Q3 (c)); since 2026-11-30 (`RouteKind.cableAir`)
  it is a flat 32-voxel (2-block) limit off the last support everywhere, treating a pin as an ordinary end. Valves and sensors in
  existing worlds stay pinless on the nearest-cable rule (plan option B) until a wrench turn or a laid signal route to
  them gives them a pin (Q5), which the player is told. Behaviour change for those old fittings (2026-11-30): each keeps
  the cable the old rule first gave it (noted, saved as `wire`) and no longer jumps to a nearer cable laid later; to
  rewire one, lay a cable to its pin or turn it with the wrench. A cable to a new pin beside an old fitting had pulled it
  off its own (two outputs on one cable). `fitting_pin_old_wiring_kept_*`. Saves: valve `head`, `pin`; sensor
  `pin`. `fitting_pin_*`, `wrench_turn_fitting_*`, `cable_air_reach_to_pin`, `pipe_valve_refit_and_one_cable*`.
- 50V/200V steam turbines take water damage: over 10% of the inlet liquid while the shaft turns above 20% speed burns them out (`FailureCause.WATER`, repairable; the repair drains the inlet). Baughn 2026-10-26; `oil_steam_turbine_floods`. A casing drain throws away 0.5% of the inlet volume a second in liquid water (Baughn 2026-10-29: condensate must get out, slugs stay fatal).
- Cable slots removed: meters, electrical/voltage/thermal probes and lamp sockets have a built-in cable (LV, MV for the
  200V socket, copper thermal cable); Ground Cable has no GUI. Kept: transformer (turns), hub (side selection); the
  breaker's went too (Baughn 2026-11-17: MV contacts, trip current in its GUI; an old piece sets that once); lamp supply and temperature probe slots are optional. Old cables stay in the hidden slot and drop on
  break. Guarded by `CableSlotCases`, `GoldenSlotsCase.removedCableSlots`.
- Six-node blocks (and voxel blocks) are waterloggable (`SixNodeBlock`, `VoxelNodeBlock`; test
  `port26_waterlogged_cable` in `PortHelperCases`). Shorting in water: not done.
- Failure: one per network of connected nodes per tick, the worst; the rest are relieved
  (`sim/Simulator.java`, `sim/process/destruct/FaultNetwork.java`; `BurnChainCases`).
- Removed: copper tools and armour, EA copper ore and copper ingot (vanilla copper), 50V/200V condensators, the
  50V/200V heat turbines (replaced by steam turbines with built-in generators; uncraftable from 2026-10-14, then taken
  out of the code on 2026-11-23, Baughn: none were left on the server), the Modbus TCP server.
- New in 26.x: oil (lakes, tar sand, pumps, heaters, boiler, column, flare stack), pipes and the fluid core, steam
  turbines, voxel cables (see voxel-cables.md), cable kits, chisel, item capabilities on machines (`ItemCapabilityCases`).
- The Portable Electrical Mining Drill's 3x3 mode digs the 3 x 3 square one block deep across the face dug from, as
  other mods' mining hammers (Lashtear 2026-12-02, Baughn's OK): 1.12 dug a world-aligned 3 x 2 x 3 box (two layers
  when digging down). The face is the last one clicked on that block (`DrillFaces`), else the look axis (`DrillCases`).
- The Mining Drill digs at full strength whatever is pickaxe- or shovel-mineable (tags) or glass (Baughn 2026-12-15).
  The port's block list had lost podzol, coarse dirt and red sand (1.12 metadata of dirt and sand), so the drill dug them
  slowly and its 3x3 left them standing; the tag also brings mud, soul soil, paths, concrete powder and tar sand
  (`DrillCases`, the soil cubes).
- Exploding machines (pressure vessels, big batteries, capacitor banks, overspeed) leave a wreck instead of vanishing
  (Baughn 2026-12-02; `Wreck`, `WreckCases`): 1.12's explosion removed the block and dropped nothing. The blast is as
  before; the wreck says what destroyed it on a right-click and gives iron/copper nuggets when broken; config
  `failure.wrecksRepairable` (default off) allows a rebuild with one of the same machine. Burnt devices draw under a
  translucent ash texture instead of 1.12's near-black soot multiply. A tank box bursts whole (Baughn 2026-12-04, todo
  #710: one tear for the box): every block is wrecked by the one blast and remembers the box (saved `wreckBox`), so its
  lowest corner draws one torn shell over all of it; a block of it broken or rebuilt breaks the box up into one-block
  wrecks (`WreckCases` `wreck_tank_box_bursts_whole`).
- Lamp sockets keep monsters from spawning naturally within 9 blocks (Manhattan) only while lit (Baughn 2026-10-27;
  1.12 did it for every socket, lit or not). 1.12 deleted every new monster in range, which also took mobs from spawn
  eggs, soul gems, spawners and summons; 26.x refuses only NATURAL spawns, at the spawn position check (nero
  2026-12-02), so patrols, sieges and spawners come as they would without the lamp. Mobs already there, endermen and withers stay (`MonsterPopFreeProcess`, `LampMonsterCases`).
- New in 26.x: the Electrical Engineer's Ledger (`eln:handbook`, Baughn 2026-10-27), a GuideME guide (`eln:handbook`;
  GuideME optional). Book + 4 copper cables; every player gets one once, when a slot is free (persisted NBT
  `eln_handbook_given`). EA ships a stub start page; a content mod adds pages under `guides/eln/handbook/` in its own
  namespace and calls `Handbook.setStartPage` (`mods/eln/handbook`, `HandbookCases`).
- New in 26.x: the servo layer (`mods/eln/robotics`; Baughn 2026-11-02: the servo layer first, 200 V only, players ride
  the carriage now: "an elevator would be the earliest truly useful output"). The first device is an elevator:
  - A Linear Servo Drive (`eln:transparent_node@5504`) with a Servo Rail mast on its top, 2 to 32 blocks, moves an
    elevator car up and down on the drive's front side: a cabin 3 x 3 x 3 outside (Baughn 2026-11-05; about 2.5
    inside) over the 3 x 3 blocks in front of the drive, its back wall on the rail side, the side walls and roof solid,
    the front (away from the rail) open. The plate is the car entity (3 x 3 x 1/16); the walls and roof are its part
    entities (`CabinWall`, thin boxes from the car's frame), solid as the plate is: on the client to its own player,
    on the server to every creature but players. The whole cabin sweeps the shaft (a block or a creature outside it in
    the way stops it); creatures already in the cabin go with it. A stopped car has floor ghosts under all 9 blocks.
    GameTest `servo_elevator_cabin_walls_hold`.
  - The car's panel (`ElevatorPanel`, a thin board inside the back wall; Baughn 2026-11-05: real parts in it): 3 x 4
    slots, each empty or holding an Addressable Button or Light, put in by clicking a slot with one in hand (sneak with
    an empty hand: it comes back). Slot i's address is the panel's first address (the drive's screen, "Car panel
    from") plus i, left to right and top to bottom as a rider sees them. A button slot sends `press` from its address
    when clicked; `power` to a slot's address lights its lamp. The drive keeps the slots (NBT `panel`, `panelBase`,
    `panelLit`; they drop when it's broken) and a bus port per filled slot on its own bus (the travelling cable:
    nothing moves block to block); the car shows them (synced entity data). GameTest `servo_elevator_car_panel`.
  - Floor Sensor (`sixnode/busdevice`, id `6 + (117 << 6)`; Baughn 2026-11-05: floors found by sensors, not markers):
    the proximity sensor's model, an address in its screen, a bus pin in a voxel block. Register 0 is 1 while a car
    stands with its floor level with the floor of the sensor's block, up to 4 blocks across; when that starts it sends
    `arrive` (index 0) to everyone from its address. Recipe: an Electrical Entity Sensor, a cheap chip and Field Bus
    Cable. GameTest `servo_elevator_floor_sensor`. The car's floor
    stops level with the drive's foot at the bottom and with the top rail block at the top.
  - Commands (Baughn 2026-11-05: the drive is a plain actuator, an addressed RS485 device; no Station Markers, no
    setpoint bands, no panel stepping): its setpoint wire, a share of the travel to the nearest block, while connected;
    else its registers on the bus: 0 target (blocks above its foot), 1 position, 2 speed limit (m/s, 0 none), 3 state
    (idle, in position, moving, fault), 4 load (kg). It takes `write` (0 and 2), answers `read` with `reply` to the
    asker, and sends `fault` (its code) to everyone when a fault starts. Its address (17..255, NBT `addr`) is set in
    its screen (an empty hand). Every planned stop is on a whole block. The Station Marker stays registered (worlds
    that hold one load cleanly) but has no recipe, isn't in the tab, and a click says it's no longer used; the old
    `proportional` NBT key is ignored. The car's panel accepts Addressable Buttons and Addressable Lights (see above).
  - Connections: 200 V on the back. Every pin is on a flank's floor edge (Baughn 2026-11-05: a ceiling pin can't be
    wired with the rail on top; several pins per edge, as the displays): seen facing the flank, the left flank has the
    setpoint in the middle, in-position on its left and position (share of the travel) on its right; the right flank
    enable in the middle (unconnected counts as enabled), fault on its left and the bus on its right. A plain cable
    meets only the middles; voxel cables meet each pin (Machine API 1.1: `CablePosition.FLOOR_LEFT`/`FLOOR_RIGHT`,
    `bus(face, position)`, `FacePins`, `VoxelNode.connectPeerPins`). GameTests `servo_elevator_driven_over_the_bus`,
    `servo_elevator_follows_its_setpoint_wire`.
  - Each client steps its cars from its own set (`ElevatorCar.CLIENT`), kept by identity: Entity's equals is its id,
    and a car left over from before a relog in the same client process (a disconnect removes no entities) hid the new
    session's car with the same id, which then never moved on that client (AdventurAgent 2026-11-26, live since the
    servo layer). Cars of a level gone are dropped as the client steps them.
  - Level runs (Baughn 2026-11-26: one path system for servo cars, straight paths in any direction first, curved tracks
    later): the car moves along a `motion/Path` (`StraightPath`: origin + axis x s). A rail placed on the drive's top
    stands up, or lies along the flank the player looks along (not 60 degrees or more down); laid on that way, beside
    the car at its height (a guide rail on the cabin's back wall, so the drive's faces stay free for its cables), it
    makes a level run: the car goes as far as the rail beside it (2 to 32 rail blocks past the one on the drive; the
    registers count blocks along the path). The drive takes its direction from the rail on its top (`scan`) and saves it
    (NBT `axis`, absent: up), so a reload with the top rail gone keeps the car on its run; the rail turned another way
    puts the car back at the start of the new path (riders other than players stay where they were) and removes its old
    floor ghost. A level run is read only as far as its chunks are loaded (reading on would load them), and its clock
    stops while the ground the car stands on or moves into next isn't loaded. The load's force is its weight times the
    path's grade where the car is, so a level run costs only its idle draw. Floor ghosts, obstruction and riders as on
    an elevator; a creature jumping clear of the plate on a level run isn't carried (the trailing wall can pass through
    it). A Floor Sensor beside a level run reads a stopped car level with its floor, as it does an elevator's. GameTests
    `servo_level_run_moves`, `servo_level_run_obstruction`, `servo_level_run_reloads_mid_move`,
    `servo_level_run_reloads_without_its_top_rail`, `servo_level_run_turned_to_an_elevator`, `servo_rail_placement`.
  - Electrics: a Machine API consumer (`Machines.forElement`, the API's first new device): 200 V, rated ~3 kW (40 W
    idle plus lifting 120 kg net, two riders over the counterweight, at full speed; tsugumi-lab's choice),
    `Brownout.SLOW`. Each tick it asks for its step's work against the net weight over 80 % (a counterweight balances
    the car and 40 kg; players count 80 kg, other creatures by size): a car carrying more than 40 kg pays to go up, an
    empty or lighter one pays to go down (it lifts the counterweight), and the other way costs only the idle draw. It
    moves only as far as what it got pays for: short, it goes on from there at the speed paid for, its new top speed what the line keeps
    delivering (continuous in position; the speed steps down, a lift braked by its load). So a weak or starved line, or
    a load over its rating, makes a slower car that still arrives; the machine's buffer (two ticks of rated power) can
    pay for a faster first second. Top speed also follows the line: 2 m/s at 200 V, 1 m/s^2, a sag or recovery
    mid-move retargets it (up only once energy piles up in the buffer, so a starved car doesn't surge and fall back);
    below 30 % of 200 V it holds, and runs again after half a second over 35 %. On a line weaker than it, the API keeps
    it at the line's maximum power (about half the volts) instead of pulling the line down.
  - Heat and trips (the API's heat model): 4 kJ/K, 4 W/K to the ambient where it stands (EA's Ambient), heated by
    the idle draw and the motor's losses; 80 K over its ambient (as the old drive: 100 C at 20 C, 170 C in the
    Nether, where it idles at 100 C) it trips, faults and holds, and runs again 3 s after it is 30 K under that (as the
    old drive's 50 K over ambient). The API's trip is a rise over ambient, so a hot biome costs it no margin. Over 1.3x 200 V it trips (fault "overvoltage") and
    holds until the line has been under 1.1x for 3 s: a servo amplifier's protection, so it never burns. A trip stops
    the car dead, as any fault; a dead line brakes it where it can (lifting, it stops at once). Reloaded mid-move, its machine runs
    on (the API keeps a running machine's state).
  - Safety: before each step the car and its riders are swept to the next position; a block or a creature that isn't
    riding stops it dead (fault; it clears on the next call or an enable toggle). Disabled, it stops at the next whole
    block it can; a dead line brakes it where it can.
  - Sync (design: Argon's review): the drive owns the motion (a Segment on its own saved clock, which stops while its
    chunks are unloaded) and places the car on the server; clients get the segment (`SegmentPayload`) and run it on a
    local clock, carrying their own player after its tick. The car has no vanilla position sync and is not saved. On
    the server it is solid to mobs and items, which it carries, but not to players, whose positions there are a round
    trip late. A stopped car has a floor ghost under its plate (a player logging in on it stands on that). A mixin
    keeps a rider from the floating kick when allow-flight is off.
  - Departures from the design: the panel is a part entity (the car's collider is only its plate, so the plate can't
    also be the panel's hitbox; its id is the server's entity counter's, sent in the car's spawn packet, never assumed
    to be the car's + 1); joiners get the segment in the car's pairing bundle rather than in startSeenByPlayer
    (which runs after the spawn bundle); on the server, riders' sweep is clipped to the car's column (a rider's
    overhang meets the landing, it doesn't fault the car) and a player up to 1 m off the top (a round trip late) still counts as a rider.
  - Tests: `ServoCases`, `DriveTest`, `SegmentPropertyTest`, `StationsTest`, `RidersTest`, `SegmentPayloadTest`.
  - Curved tracks (track B, Baughn 2026-11-27): a Track Kit (`TrackKitItem`) on the shared placer (`TrackPlacer`, a
    `RoutePlacer.Spec`) lays a track from a drive with no rail: corners clicked at any heading (block centres), a
    sneak-click a stop the track runs straight through (the next leg kept in line; the last point sneak-clicked undoes),
    the last point clicked again finishes. Corners round into arcs as wide as their legs allow (each leg shared between
    its corners, 1.5 m kept straight at stops and ends), at least 3 m; 2 to 64 m. The drive keeps it (NBT `track`) and
    its car follows `motion/TrackPath` (s = arc length: Baughn, integer distances not needed on a curved track): its
    stops are the ends and the straight-through points, register 0 and the setpoint go to the nearest, a disabled car
    brakes to the next, floor ghosts at stops; corners at most sqrt(LATERAL_ACCEL r). Clients get it by `TrackPayload`.
    On a track that isn't one straight axis run the cabin is round (`ElevatorCar.round`): riders kept within 1.44 m of
    its centre (client for its player, server for creatures: `Riders.clampInside`), 24 thin world-aligned rim posts
    (`CabinWall` POST) against outsiders and reach, a door of posts within 40 degrees of away-from-the-rail, open only
    standing at a stop; drawn with a beam for the rail 2 m beside the car (no rail blocks). Walled cabins keep to
    straight axis runs. GameTests `servo_track_kit_lays`, `servo_track_runs`, `servo_track_round_cabin`,
    `servo_track_corner_speed`. Track Kits stay out of the Toolbag (Baughn: "hard to fit a railway in a bag that size"; its
    sneak-click opens the radial, which a stop needs). Not yet: the car's panel stays at the
    walled cabin's back wall.
- Tools (Baughn 2026-11-03): a pickaxe breaks machines, devices and pipes as fast as stone, shears break cables as fast
  as wool; in a block holding both, the part under the crosshair decides. No part breaks in under two ticks, so with
  vanilla's pause after each block it is at best one part per 7 ticks (`node/BreakTool`, `BreakToolCases`).
- All cables explicit (Baughn 2026-11-18, #515: first the probes, then "the same for every other device as well; I'd
  like all cables to be explicit"): every device that goes anywhere is placed off centre, with pins, also when clicked
  in the middle of a free face. Before, that click put it in the face's own slot, where it drew cable stubs to the
  face's edges and met a machine beside it by EA's edge rule; now a cable is laid to the machine. Devices already in a
  face slot are left as they are and keep working. Devices that never went anywhere (the redstone converters, power
  switches, analog vuMeter, loggers, signal processor, bus devices, lamp sockets and supplies, ...) still take the face.
  A pin's click target is a voxel larger than the pin is drawn. `ProbeInMiddleCase`, `GeometryCase`.
- Turning voxel devices (Baughn 2026-11-18, #512/#513): a wrench click on a device placed off centre skips fronts at
  which it doesn't fit and turns to the next one clockwise that does (with none it stays and says why); a press of the
  wrench key (C) with such a device in hand turns its placement preview the same way, and the click places it as shown.
  The chosen turn is kept per player for that kind of device until changed (or logout), not reset after placing.
  `WrenchSkipsCase`, `TurnBeforePlacingCase`.
- One wrench turn (todo #556, Baughn 2026-11-21): every device turns by the shared helpers
  (`SixNodeElement.onBlockActivatedRotate`, `TransparentNodeElement.wrenchTurn`, `FluidPlacement.Turnable`), and a
  wrench click on a device is used. Before, the wind turbine's click went on to the held item (a six-node cable's
  wrench toggled colour care, now removed; the click is still used). A socket that only looks right one way up (the sconce) still turns by half turns
  (`SixNodeElement.wrenchStep`), and the Modbus RTU still turns only on a floor or ceiling, as in 1.12.
  `wrench_turn_*`.
- One "No power" for every machine (Baughn 2026-12-21): a device that needs line power (`node/PoweredDevice`: every
  Machine API element and the older line-powered machines) says "State: No power" first in Jade while it is switched
  on and its supply is under 2 % of its nominal (`MachineCore.UNPOWERED_RATIO`, the Machine API's threshold);
  switched off (its lever, a GUI toggle, a transmitter not told to send), it doesn't. An oil pump cut off by an
  unjoined cable said "Pumping crude". `no_power_state`.
- One way to write a quantity (todo #553, Baughn 2026-11-21): screens, Jade, tooltips and item names format volts,
  watts, joules and temperatures as the meters do (Meters: "230 V", "1.50 kW", "85.0 °C") and
  percent as a whole number, rounded down (`Utils.plotPercent`, "50 %"; only full reads "100 %"; 1.12's meters showed "50.0%"). A power tier reads "48 V",
  "230 V", "400 V", "11 kV" (`CableSpec.voltsLabel`) in cable kit and winding names, the toolbag ring and the wire
  drawing and pole screens; the pole screen's line voltage lost its two decimals. Power sliders (teleporter, turret,
  energy converter, heat furnace) read "5.00 kW", not "5000 W". Tank lines in Jade switch to buckets at a bucket of
  capacity (`EaUnits.tank`, "700 mB / 4.0 B", the fill rounded down so a tank short of full doesn't read full). Temperatures over
  999 °C read "1.00 k°C", as the meters already did.
- A space between a number and its unit everywhere players read one (Baughn 2026-12-18; 1.12 and this port until then
  wrote "230V", "1.50kW", "50%"): readings ("1.50 kW", "-3.20 mA", "85.0 °C", "50 %"; the SI prefix goes with the unit,
  `Meters.of`), tooltips, Jade, screens, and item names ("230 V Compressor", "10 A Diode", "On/Off Regulator (1 %)":
  `ElnLang.shown`). Descriptor names, which key saves, recipes and eln-ids.json, keep their old spelling
  ("230V Compressor"). Angles stay unspaced ("45°"), as SI writes them.
- Names players read that differ from 1.12's (Baughn 2026-12-18; `ElnLang.shown`, the descriptor names keep keying
  saves and recipes): "Energy-Saving Light Bulb" (1.12 "Economic"), "Light Grey Brush" ("Silver Brush"), "Wall Lamp
  Socket" and "Projector Lamp Socket" ("Lamp Socket A", "Lamp Socket B Projector"), and sulphur in UK spelling
  ("Desulphuriser", "Sulphur Dust"; ids and the `c:dusts/sulfur` tag keep sulfur). UK spelling and hyphens elsewhere
  too: "Analogue Clock", "Cost-Oriented Battery" (and the other four), "D/JK Flip-Flop Chip", "Op-Amp", "All-Meter";
  dye names in cable jackets, windings, the Toolbag and the Wire Drawing Machine read "grey" (`BusChannel.dyeName`).
  The rubber chain's line-powered machines read with their voltage (Baughn 2026-12-21): "230 V Polymeriser", "230 V
  Desulphuriser", "230 V Industrial Resin Collector", "400 V Steam Cracker"; so do
  "400 V Auto Miner", "48 V Smelter" and "48 V Steam Oven" (Baughn 2026-12-22). The Electrical Furnace has no voltage of
  its own: its heating element sets it, and its tooltip says so. The same day the other line-powered devices followed: "400 V
  Electrical Anvil", "400 V Experimental Transporter", "48 V Computer", "230 V Linear Servo Drive", "48 V Small Active
  Thermal Dissipator", and the antennas by voltage instead of Low/Medium/High ("48 V Power Transmitter Antenna").
- Device refusals on the action bar (todo #554, Baughn 2026-11-21): placement refusals, the pole spans' and pole gear's
  messages, a burnt device's repair hint, mode toggles (electrical tools, flashlight), the brush
  being dry and the resin pot's reading go to the action bar instead of the chat, as most devices' messages already
  did; a cable kit on a pole says so on the route note line. Meter readings, the wireless analyser's report, the
  unloadable-device notices, the pole transformer's foot warning, the toolbag shears breaking and debug output stay
  in the chat. `burnt_heat_furnace_cools_and_burns_nothing`.
- Engines choke on crude and residue (refinery M1b, todo #590, Baughn 2026-11-23: off-spec fuel loses power at once,
  fouls over a threshold and chokes the engine past a further one, "set such that any halfway sensible distillery does
  not trigger it, but it can be triggered if the distillery is built badly and/or run completely uncontrolled"). Fuel
  whose coking index reaches its class's choke chokes it: no fuel taken,
  no power, no damage, until the fuel in the vessel is diluted; piped full (the filling valve shuts at 90 %) or with
  under a bucket free there is no room to, and breaking the engine empties it (a drain or purge is the owner's call). The rule is
  live on the vessel, so nothing new is saved. The furnace burner never chokes. By class (Baughn 2026-11-24: piston
  engines can't run heavy oil at all): `TURBINE_CHOKE` 0.18 for the Gas Turbine, between heavy oil (0.15), which it
  burns and fouls on since M1, and dead crude (0.216), so crude and diesel with over ~17 % residue choke it and no fuel
  that worked before does; `PISTON_CHOKE` 0.05 for the Fuel Generator, calibrated from the Still Pot's GameTests: a
  sensible still's cuts (gasoline 0.000, diesel 0.022) pass, a pot overfired at 25 kW (0.10-0.17), heavy oil and a
  heavy cut choke it, a 15 kW overfired batch (0.03) only fouls it. Jade: the turbine's Status and
  the generator's State say "choked" and the fix; a refused start click says why on the action bar.
  `gas_turbine_crude_chokes` (was `gas_turbine_crude_derated`), `fuel_generator_residue_chokes`, `still_pot_overfire`, `still_pot_sensible_batch`, `FuelQualityTest.theChoke`, `thePistonChoke`.
- Viscosity shown (design item 6 A, todo #590): Jade on pipes, tanks and pipe sensors, and the engines' fuel quality,
  give the liquid's viscosity in words, with mPa s under 1 Pa s and the ratio to the game's water (whose 0.25 mPa s
  is what flow compares against): "thick heavy oil, 199 mPa s, 800x water; heat or dilute" (bands by Neon: thin
  under 15x, syrupy, thick from 200x, tarry from 5000x; the engines' lines without the fix, as engines ignore it). A
  thick liquid's line is in the headline, so cold residue that won't flow says why without sneaking; else it is a detail
  (one rule for every container, Baughn 2026-11-28). None for water or gas (`EaUnits.viscosity`, `putViscosity`).
  The pipe sensors gained the line, not a viscosity signal. `pipe_jade_viscosity`, `FuelQualityTest.viscosityForPlayers`.
- An edge's liquid viscosity is its two ends' by their shares of its resistance (Baughn 2026-11-26, option A'): an edge
  between two nodes is the two halves of a resistance in series (FluidWorld's couplings: `k = 1 / (rA + rB)`), and each
  half now goes at its own end's temperature, the same liquid (`FluidEdge.shareA`, `CoreStep.mu`). It was all at the
  upstream end's, so a cold tank's oil out through a heated pipe crawled at the tank's viscosity although the pipe holds
  nearly all the resistance (a tank's large flange next to none): the Pipe Heater sped such a line up only 1.3x (now ~1.6x in `pipe_heater_thins_heavy_oil`).
  A device link (a valve) is its own resistance between its two runs' halves: the halves go at their own ends', its own
  at the upstream end's. A downstream end with no liquid gives none of its temperature. Water's viscosity
  is a constant, so water is unchanged, bit for bit. `pipe_heater_thins_heavy_oil`.
- A broken pipe's contents are deleted (Baughn 2026-11-25: the extreme pressures players see are most likely the pipe
  deletion behaviour squeezing a piece's fluid into its neighbours). Breaking a piece (mining it, the shears, an
  explosion, a junction going with its arms) deletes its share of its run, by volume, every species and its energy;
  the pieces left keep theirs at the same pressure and temperature. A straight run already did so (a rebuild writes
  the old run's lump into every piece it had, then sums the new runs from the pieces left), but a junction left with
  one arm gave that arm all its contents: a run of water at 10 bar went to 4600 bar and burst on the next step, steam
  at 7.7 bar to 10 bar. The commonest case was a pipe extended from another's end inside a block (a two-armed junction)
  with either arm broken. Now the junction's contents go with it (`VoxelNode.pruneJunctions`). A burst pipe vents and
  stays; breaking it afterwards deletes only what is left in it. Tanks are unchanged (they will drop as items).
  `pipe_break_deletes_*`, `pipe_junction_goes_with_its_arms`, `pipe_junction_prune_keeps_run_water`.

### Multi-fluid pipes (2026-11-03)
- Baughn: EA pipes carry oil "the complex way": fluids are data (datapack species JSON), Raoult mixing within a
  miscibility group, fluids no species names refused at EA's capabilities, viscosity depending on temperature now
  (solidifying later, if ever), crude as one species, fire from hot leaks as a last phase.
- The fluid core carries any species (simulation.md); water and air alone are bit-identical to the two-species core.
- Oil devices on EA pipes through PortBridge (content.md, Oil). The separator's outlet flange moved from 2.7 to 4 px up
  so a pipe end can meet it (Baughn: "definitely move it"); the pipe router reaches flanges off its lattice by a jog.
- A pipe's open end passes liquid as far as it is wet (Baughn: a part-full run held its puddle; water too).

- **Real-world voltages and realistic converters** (2026-11-06, board #55): tiers 48 V / 230 V / 400 V / 11 kV (1.12: 50 /
  200 / 800 / 3200 V), signals 0-5 V (1.12: 0-50 V), names follow ("48V Macerator"); the 230 V cable carries 3 kW. DC-DC
  converters take up to 64 turns a side; a core has a volts-per-turn limit (cheap 4, average 8, optimal 16 V): past it the
  core saturates, draws a magnetising current and heats, and the converter burns; a winding over 1.3 x its cable's
  current heats it too. The Variable DC-DC Converter taps its secondary by a signal on its front. Old converters are
  rewound once and kept as built (no saturation) until changed (docs/persistence.md).
- **Static device parts are drawn by the chunk** (2026-11-12, board #67): the client's frame at a base of machines
  went mostly to device geometry sent again every frame. Of three options (coarser coil ends, geometry kept on the
  GPU, static parts as chunk geometry) Baughn chose the last as the end state. Past the 64 blocks a block entity is
  drawn within, a device used to vanish whole; its parts in the chunk now stay, without what moves or glows ("keep
  them visible; it's an improvement even without the details"). Client config `rendering.staticPartsInChunks` turns
  it off (docs/rendering.md).

### Links freeze (2026-12-01, todo #681)

Baughn: stored joints are authoritative for every link of a voxel cable; contact rules make links only when a player
lays or places something, and write what they find as joints (before cables may rest on cables and pipes, where contact
would wire things by accident). Legacy terminals (machines beside cable ends) are in the same batch, with the Machine
API telling a placement from a chunk load by itself (where a block entity was hosted is saved: API 1.3.0). Contact no edit wrote is no link; it is
to be shown as unjoined (a rendering issue, its own todo). A single-step switch, `[cables] linksFrozen` (on), the rules'
mode kept for one release as the in-jar rollback; a world rollback is a snapshot. An older jar loading a save this one
wrote keeps the editors' (non-implied) joints this jar wrote beyond what its rules give, and logs them once each
connect ("no rule gives now, not linked": first 20 a session); they link nothing there. Details: voxel-cables.md,
Stored links; persistence.md (`lf`, `ld`).

## Behaviour changes vs 1.12

- Rheostats (the six-node Rheostat and the Large Rheostat) are at full resistance with nothing connected to their
  control pin (Baughn 2026-11-27); 1.12 read the free pin as 0 V, nearly a short. A connected signal at 0 V still
  gives the minimum. `NbtElectricalGateInput.normalizedOr(unconnected)` is the helper for such defaults. GameTests
  "wp9a rheostat unconnected", "wp10b large rheostat unconnected".
- Solar panels (Baughn 2026-11-25, option B+): a single-diode curve (`sim/PvCurve`, `PvSourceBipole`) instead of
  1.12's constant-power source (full power anywhere from 2/3 Umax to Umax, none above). The old Umax is now the
  open-circuit voltage of a 10 C panel in full sun (Baughn: strings built for 114 V must not burn their cables, "we've
  got some plants in the cold"), and the old Pmax the best power on a hot noon (45 C panel): 2x3 520 W at ~88 V, small
  65 W at ~11 V. The
  panel has a slow thermal load (sunlight heats it, the power taken out and the air cool it; wind and rain cool it
  faster; ~25 K over the air at full sun, tau 60 s): Voc -0.35 %/K, Isc +0.05 %/K. Below 0 V a bypass diode. Wired
  straight to a battery it works as a current source below its peak; MPPT controllers get the rest. Jade shows the
  delivered power and the curve's best point; the tooltip its best point and open-circuit voltage. Driven backwards (a
  reversed battery through its bypass) it heats with what it takes in and its terminals' I^2 R, and burns at 150 C
  (a small panel on a reversed 48 V battery does; a 2x3 panel's terminals limit the current below that).
- A 1 kV cable tier (Baughn 2026-11-25, for solar strings): tier 7 (`CablePart.KV`), appended (tiers are stored by
  index in places), between 400 V and 11 kV in voltage order (`CableSpec.POWER_TIERS`, `rank`, `stepTier`). Preset 1.5 mm²
  (13 A, as the 400 V hand kit), trips at 1.3 kV, three insulation layers on the 230 V wire machine (not the 48 V one); by hand a fourth rubber
  round the 400 V kit's recipe. Its jacket is a red and black twist (`textures/block/cable/cable1kv.png`, drawn in its own
  colours: its spec's colour is fixed and a brush refuses it), and its splice sleeves are brass, so a joint is told from a cable merely lying past (Baughn:
  a try-out for cables lying on each other). Its voxel tier finds its mask and render through a hidden six-node "1kV
  Cable" descriptor (six_node@2068), as the other power tiers do.
- The defence turret is a 1 kV device (Baughn 2026-12-14). It switches on from 660 V and off below 540 V, as in 1.12,
  which the 400 V tier's cable (trips at 520 V) never reached, so it is named "1kV Defence Turret" and takes the 1 kV
  tier's cable resistance. It is damaged above 1300 V, where that cable trips (1.12: 1050 V, 5 % over nominal).
  Registry name `800v_defence_turret` unchanged; recipe id `1kv_defence_turret`.
- MPPT charge controllers (new, Baughn 2026-11-25, board #79): a wall-mounted six-node buck converter between panels
  and a battery, four terminals (panel + top, panel - left, battery + bottom, battery - right of its front), as EA's
  panels and batteries float. `BuckConverterProcess` couples the two ports each pre-step iteration (output = ratio x
  input voltage, output power = efficiency x input power, no backward flow), `MpptTracker` sets the ratio each step;
  the battery's charge voltage (screen slider, 57.6 V to start) is its output limit. MPPT Charge Controller: perturb and
  observe, 350 V, 2 kW, 94 %; Advanced: incremental conductance, 700 V, 8 kW, 97 %. The input ratings are open-circuit
  volts (two and five 2x3 panels in series at -20 C, with margin), watched with the usual budget (`DifferentialVoltageWatchDog`).
  Over its rated power the converter puts the panels up their curve within its own solve (as the output limit). A charging
  current limit (screen field, 5 A to start: a small bank takes far less than panels give) works the same way. It says
  why nothing flows (battery above the charge voltage, panels below the battery, no battery). No heat (its losses are not simulated).
- Meters, probes and power sockets no longer burn at their (former slot) cable's voltage: those watchdogs are off.
- Fires lag their setting (oil ~20 s; an oil flame goes out below 15%), take time to relight (`sim/Fire.java`, `FireTest`). A coal fire
  (the stone heat furnace, Baughn 1573753560456499223) has an air valve, 5 s, and a hot bed that spreads towards it over
  ~3 min and cools over 300 s with the air shut; it burns at the lesser (plus 3 % of its bed past a shut damper), so a
  regulator cuts it in seconds and a hot bed answers at once; a shut fire smoulders until its bed is down to embers, and
  a firebox over ~350 C lights fresh coal at once. The stone furnace has a stone furnace's mass, ~600 J/K (was ~13 J/K,
  which four chambers heated 190 K/s past any regulator). With an Analogic Regulator the stone and fuel heat furnaces run
  a tuned PID (`RegulatorProcess.setPid`: derivative on the measurement, no windup, gains per furnace); with a regulator
  the stone furnace has no 10 % command floor. `FurnaceControlCases`, `RegulatorPidTest`.
- Battery wear divided by `batteryLifeFactor` (default 25), doubled every 10 C above ambient, up to 4x at low charge.
- Burnt devices (Baughn: they kept their temperature, made their sounds and opened their GUI) keep only
  their thermal loads in the simulation: they cool to ambient and do nothing else, make no working sound or
  animation, give no light, and a right-click only says what repairs them (a meter still reads them); no GUI.
  Contents drop when broken. See simulation.md "Failures"; `BurntCases`.
- Stone heat furnace leaves its fuel's crafting remainder (nero 2026-11-14: it ate Occultism's unbreakable core piece,
  which a vanilla furnace gives back): it asks the stack (`ItemStack.getCraftingRemainder()`, so per-stack remainders
  count) and leaves the remainder in the fuel slot, or drops it at the furnace if more fuel is still in the slot. 1.12
  gave an empty bucket for items named "bucket" and nothing else. It is EA's only slot that burns items. GameTest
  "wp10b heat furnace leaves its fuel's remainder".
- Repair parts cost less than the device (Baughn: a stone heat furnace took a Machine Block, which cost more than the
  furnace). Jade shows a burnt device's cause and repair part.

  | Device | Old repair part | New |
  |---|---|---|
  | Stone Heat Furnace, Fuel Heat Furnace | Machine Block | Combustion Chamber (4 stone) |
  | 50V / 200V Electric Heater | Cheap Chip (overvoltage), Machine Block (overheat) | its 50V / 200V Copper Heating Corp |
  | Large Rheostat | Machine Block | Power Resistor |
  | Other machines that overheat (thermal dissipators, smelter, boiler, column base, compact steam turbine) | Machine Block | Copper Thermal Cable |
  | Machines on overvoltage (macerator, compressor, magnetizer, plate machine, exporter, pumps, ...) | Cheap Chip | unchanged |
  | Electronics, transformers, capacitors, shaft machines, cables, batteries, HV gear | by kind | unchanged |
- The FE exporter is a transparent node: it burns out in place and can be repaired instead of vanishing; old
  simple-node saves are upgraded on load (`transparentnode/energyconverter/ExporterSaveUpgrade.java`,
  `ExporterSaveUpgradeTest`). `SimpleNode` and its block/BE/item are gone.
- Nodes that cannot load (including a `LinkageError`) are kept as orphans and written back unchanged; an orphan is
  dropped, with a warning, when its block is removed, and placing a six-node device on its block is refused
  (`node/NodeManager.java`, `NodeSaveLoadTest`, `SixNodeBreakCases`). A node whose save throws is written with its
  last good data instead of being left out. Nodes whose block is gone leave the simulation (`node/NodeOrphans.java`,
  `/elnlab remove`).
- A six-node face whose device cannot load is kept as saved data and the face stays taken (placing on it is refused
  with a message; breaking the block discards it, also a voxel block holding nothing else) instead of being dropped
  from the next save (`SixNodeLoadTest`, `SixNodeBreakCases`).
- An `electricalAgeWorld<dim>.dat` or `.dat.bak` with bad content is renamed to `*.corrupt-<time>` instead of being
  overwritten by the next save; one that can't be read at all (permissions, I/O error) is left in place and the
  dimension is not saved that session (an error at every skipped save). With no `.dat`, a whole `.dat.tmp` is loaded
  before the older `.bak` (`server/ElnWorldSaves.java`, `ElnWorldSavesTest`).
- A loaded six-node connects once, not twice; a client packet for a bad or empty six-node side is ignored instead of
  throwing (`SixNodeLoadTest`). Voxel blocks invalidate capability caches when pipe adapters come and go.
- Portable batteries charge items in the offhand too. Sounds: render loops play client-side (`sound/LoopedSoundPlayer`).

- Electrical oven: above 280 °C (Baughn: 300 first; an iron element tops out at 300) food (anything with a food component) chars to a charcoal nugget instead of cooking
  (Baughn 2026-10-23; `ElectricalFurnaceProcess.CHAR_T`). Charcoal nuggets: four to a charcoal and back; fuel for 400
  ticks (a `cooking_fuel` component). Test `wp10a_electrical_oven_chars_food_above_280_c`.

- New: the Smelter (`transparentnode/smelter`, Baughn 2026-10-23): heat from a thermal cable on its back, 20 W of
  50 V for its controls on a side; smelts at the electrical oven's rate for its temperature (same PfT table), drawing
  that heat; hoppers: top/sides in, bottom out. Model `mods.eln.cad.models.Smelter`. Test `wp10a_smelter`.

- Stone heat furnace remodelled as a coal oven (Baughn 2026-11-03, model `mods.eln.cad.models.HeatFurnace`, id
  `stonefurnace`): a firebrick oven with a cast-iron firebox door whose glass window shows the fire, as high as its
  burn level and from dull red to orange-yellow with its power (against all four chambers' 3 kW), an ash door, and a
  flue to an iron pipe's flange at the top face's centre (now a real fluid port, `HeatFurnaceElement.flue`). The 1.12 drawer that opened when a
  player came near, and the fuel item drawn in it, are gone. Test `wp10b heat furnace model`.

- Fuel heat furnace remodelled as a small oil-fired heater (Baughn 2026-11-03, model `mods.eln.cad.models.FuelHeater`,
  id `fuelheater`, parts renamed lower case): a painted housing with a cast-iron front plate, the installed burner gun
  (big, medium or small) on a mounting flange, the power and heat lamps above it, a sight port whose flame shows as
  high as the fire and from dull orange to bright yellow-white with the power (against the big burner), an iron pipe's
  flange for the fuel (originally low on the front, now on top beside the flue), a combustion air port on the back, and
  a flue flange at the top face's centre (all real fluid ports in `FuelHeatFurnace.kt`). Test `wp10b fuel heat furnace model`.

- New: the Steam Oven (`oil/SteamOven*`, Baughn 2026-10-23): steam into a port on top (as the turbine's), a 10 W fan
  on 50 V; cooks food only, at up to 280 W (twice the electrical oven's best food speed), condensing 280 W / 25% of the
  steam's heat (~500 mB/s at full speed; the rest vents as a plume); hoppers: sides in, bottom out. Model
  `mods.eln.cad.models.SteamOven`. Test `steam_oven_cooks_with_steam`.
- Devices (transparent and six-node) can be placed against any full face, not only opaque cubes (Baughn): a top
  slab, the underside of a bottom slab or stair, a stair's back, glass (`TransparentSupportCases`); a chiselled block by what is left of it (`Support`; voxel-cables.md,
  Chisel).
- Egg incubator: its windows are glass (the 1.7.10 texture left them fully transparent, so the model looked like a bare
  frame; Baughn), and the egg sits higher and larger in the nest (it was half sunk in the bowl).
- Boiler: a feedwater pipe flange at the centre of its right flank (`front.right()`), into the vessel through a check
  valve (Baughn). Device links can be check valves now (`FluidDevice.Link.kind`); a shut one is left out of the
  network's pressure limiter (`boiler_feedwater_flange`, `FluidCoreTest.checkValvePassesOneWayOnly`). A float valve on
  that inlet closes over the last 10 % of the gauge glass (Baughn 2026-11-04: a boiler shouldn't overfill; a condensate
  pump had fed one eight times its rated fill from a makeup tank). Jade shows the vessel's real water, "overfull" past
  the rating.
- Boiler: a level signal on its front (Baughn: where the dials are), analog since 2026-11-01 (Baughn: so a boiler can
  in principle run on little water, with the real downsides): the gauge glass's reading (fill of the 8 B tank) as a
  share of the signal range, which a logic input still reads high above half. Below a quarter full its heating surface
  uncovers in proportion and passes only 5 % as much heat into steam as into water, so the shell runs hot and, boiled
  dry, burns out (`BoilerElement.heatingShare`). Heat goes in on the back and flanks only. The gauge glass shows the
  fill and the dial the water temperature (0..300 C) (`boiler_phase_signal`).
- Large Boiler (2x2x2, new in 26.x): heat goes in on the six faces of its lower blocks' back and flanks only (Baughn
  2026-11-23: two rows of thermal connectors looked bad and weren't useful; it had twelve, the upper blocks' too). On
  natural draught its six Fuel Heat Furnaces put about 42 kW into the water, enough for an HP turbine at about two
  thirds of its rating (`large_boiler_2x2_natural_6_furnaces`; ten furnaces on twelve faces reached 70 kW); four on a
  1.6 bar air main still run one at full rating (`large_boiler_2x2_hp_plant_20bar`), and `large_boiler_2x2_body`
  checks that no upper face connects.
- Still Pot (refinery M2, todo #591, new in 26.x; Baughn 2026-11-24: batch first, the pot is the refinery's first rung,
  entrainment yes): a 2x2x2 kettle for batch distillation (its ghost cells `oil/GhostCells`, shared with the Large
  Boiler). One heat face (Baughn 2026-11-24: "one heat face should be sufficient"), the back of its lower right block;
  the fill low on its left flank, the steam inlet low on its right flank; the front holds the temperature signal and the
  bottoms drain. A recharge into a hot pot boils over: intended (Baughn). See docs/content.md.
- Submersible pumps, 50V (100 W) and 200V (400 W) (Baughn 2026-10-25): placed in a water source (transparent-node
  blocks are waterloggable now, as six nodes were), they push the water they stand in up a pipe from the flange on
  top: 3.5 turbines' worth of feedwater (57 / 230 mB/s), falling to nothing at 3 bar against the pipe. Power on the
  flanks, a signal on the front sets the speed (no cable there: full speed). Model `mods.eln.cad.models.SubmersiblePump`
  (`submersible_pump_feeds_a_boiler`, `submersible_pump_water_and_signal`).

- Logic and analog chips are drawn at 0.75 (a case 6 voxels across; Baughn) and, in voxel blocks, go anywhere on a
  face; pins that touch connect (docs/voxel-cables.md, devices off centre).

- The macerator, compressor, magnetizer and plate machine (50 V and 200 V; the tar sand separator shares their
  element) and the FE exporter run on the Machine API (`Machines.forElement`; Baughn: the four main machines and the
  exporter first, to test the API). Same nominal volts, rated power, energy per item and FE per joule; at or under
  nominal volts they draw exactly what their resistor drew (`MachineApiCases` runs that model alongside, at 1x and
  0.7x the line). Differences: above nominal volts they no longer speed up past their rating (the exporter takes no more than its
  maximum power); they start half a
  second after power comes (the API's power-up hold); overvoltage (over 1.3x nominal, either polarity for the
  machines) burns them at once instead of after the watchdog's budget, and a repair brings them back; the exporter
  no longer burns on a reverse voltage under -0.2x nominal; its machine holds up to two ticks of power in front of
  the FE buffer (lost when it is broken, as the buffer is). A machine's progress on the item in hand is saved now
  (it restarted on every load). Jade's "Power consumption" is the power drawn (it showed the power times the
  boosters' efficiency). Their terminal's series resistance is the LV cable's for every voltage: a 200 V machine's is
  0.025 instead of the MV cable's 0.1 ohm, at its 10 A 0.75 V less drop (under 1% more power).
  On a line weaker than the machine (its resistance above the machine's), they now draw the line's maximum power at
  about half its volts instead of their resistor's power far below that: the API's slow consumers plan on the line
  the solver shows them (its Thevenin equivalent at their terminal, read after each step), so alone they never pull it down past its maximum power (found with the Linear Servo Drive). A row of
  them on one weak line shares it as their resistors did (in proportion to their ratings, settling at their rated
  resistances when only the row together is heavier than the line); one heavier than the line takes the most it can
  beside the others (`BenchTest.slowConsumersShareAWeakLine`).

## Bugs fixed

- Temperatures read 20 °C off in five places (found by the unit consolidation, 2026-11-21): the tank's and the linear
  servo drive's thermometer lines added the 20 °C reference to a temperature already in °C, the turbine's dT added it
  to a difference (it reads in kelvin now), and the thermal cable, dissipator and heat furnace tooltips showed limits
  on the simulation's Tc scale as if in °C (1.12 did the same). The transformer screen's "turns ratio is x %% off"
  showed the literal "%%".

- Shafts stored mass^2 x 0.25 J per rad/s (linear in speed): a line's inertia grew with the square of its total mass,
  and a joule bought as much speed at 10 rad/s as at 800. Now E = 1/2 I w^2, I summed over the blocks, each sized by
  an inertia constant (Baughn 2026-10-29: realistic values now that boilers are slow); `ShaftNetwork.drive` limits a
  machine's torque from rest. Only the speed is saved, so worlds keep their shaft speeds. `wp11 shaft network`.

From 1.7.10/1.12 (carried in from the 1.12 branch, before the port): the WP16 sim audit (`AuditFixesTest`), fuse and
breaker trip points, generator energy accounting, a truth table per PAL chip (every PAL shared one).
In the port:
- 1.12 `ItemStackFilter.OreDict` masked damage to 8 bits (Mercury, Gold Plate passed as Coal Dust;
  `GoldenSlotsCase.KNOWN_MISSING`).
- Power sockets could never be connected in survival (1.12 container had no slot).
- `while(true)` hang traps in `SixNode` connection/disconnection and the thermal cable check now log and continue;
  disconnecting a node outside the simulation still drops its links.
- The thermal steps (explicit Euler, as in 1.12) could ring up where a load's C, checked for the load alone, met
  several stiff neighbours: a short voxel cable piece at a junction burnt for no reason. A step now splits into
  substeps when its stability bound asks for it (#760, `docs/simulation.md` "Substeps"); otherwise nothing changes.
- Six-node breaking takes one element and drops it (`SixNodeBreakCases`).
- A transparent device that loses its floor, ceiling or wall is broken like a block and drops with its contents; it
  used to vanish through the failure path (`TransparentSupportCases`).
- From the AGE fork's history (Baughn 2026-10-25, board #32): µ readings were 100x too small (plotValue; M added);
  a cut spinning shaft stopped dead past the cut; an empty flashlight switched on; VCA and Animal Filter had no recipe;
  NaN resistances poisoned whole subsystems (now an open circuit, reported by NanGuard); tall six-node lamps vanished
  off screen; an open breaker at 1e16 ohm on the 51.2 kV grid solved to -3e20 V (ultraImpedance is 1e12 now); the power
  socket was 1.12's stub and is now AGE's wireless outlet fed by a lamp supply's channel.
- Six-node devices (also those hosted in voxel blocks) need their wall too (Baughn): when the face they sit on stops
  being full, they drop with their contents (chiselling a block behind them doesn't count until none of it is left:
  `Support.keeps`); a six-node block with nothing left goes (`SixNodeBreakCases.LostSupport`).
  1.12 never checked: they floated.
- MNA: a cable Line ending at ground crashed the step; a removed Monopole left its pin.
- Turret shots asked for light 25 and crashed the light block (now clamped; `TurretCases`).
- Item capabilities (hoppers, pipes) never worked in any EA version; now they do.
- Right-clicking an item into a device slot (battery charger) made a new stack and copied only its energy: an X-ray
  scanner lost its filters and a used lamp came back new (lamp sockets use the same path). The stack goes in as it is (`XRayCase`).

- Three portable batteries made an empty Portable Battery Pack (1.12's plain shapeless recipe; Baughn 2026-10-31).
  `BatteryPackRecipe` sums their charge into the pack; `golden_recipes` accepts a custom recipe in a shapeless one's
  place when the 1.12 grid makes the same item. Test: `battery_pack_keeps_charge`.

- A six-node device's screen stayed open after that face was broken while the block stayed (another device or a cable
  on it, a voxel block), and its contents were both on the ground and in the screen: a dupe, or a loss for anything put
  in after. The screen now closes with its device, and dropped contents leave the inventory
  (`six_node_device_menu_closes_when_its_face_is_broken`).

- Two devices on adjacent faces of one block shared heat only on some corners: `SixNode.tryConnectTwoInternalElement`
  paired the wrong thermal loads (1.12). Test: `six_node_inner_corner_a_temperature_probe_reads_a_wall_cable_s_heat`.

- GUI packets were trusted (review of 2026-11-09): a modified client could store a NaN FE exporter power factor
  (its process then threw in every simulator tick, and the factor was saved: the server crashed again on start), a
  negative teleporter or turret power (a negative resistance), an index past the signal hub's links, the wireless
  receiver's or a lamp supply's aggregators (a throw in the tick, saved), sensor bounds of Infinity (a NaN signal;
  the stock text box sends Infinity for "1e39"), NaN through the `max(lo, min(hi, x))` clamps of the heater, gate
  source and steam valve, and names of any length. Every handler now goes through `ClientValues` (slider values
  clamped, typed numbers finite, indices in range, strings cut to 64 characters); bad saved values are clamped on
  load; the Modbus RTU caps its Tx and Rx entries at 32 each. Two bugs the same test found: a Modbus RTU with two
  or more transmitters threw on unload, and a fuel heat furnace's switch turned on with no burner was off after a
  reload (it now turns on only with a burner, as loading kept it). Test: `gui_packets_reject_bad_values_*`.
- One NaN input (0/0 from two pins at 0 V) stuck in a signal processor's `rc`, `integrate`, `pid` or `derivate` for
  good, and was saved: the program output 0 V until it was retyped. A step whose new state would not be finite is
  skipped (the state holds, as `ramp` already did), and a NaN in a save loads as 0. A watchdog that saw one NaN sample
  never fired again; it now skips the sample and reports it through NanGuard. Inductors and voltage sources load a
  non-finite saved value as 0. Tests `StatefulNanTest`, `ValueWatchdogNanTest`, `NanGuardTest`.
- A turret ended its search at the first entity in its window that its filter spared, so a cow in front of a zombie
  kept it from firing (1.12). It skips that entity now. Test `turret_looks_past_a_spared_entity`.
- Range checks ignored the dimension (1.12 `trueDistanceTo` compared x, y and z): a wireless transmitter or lamp supply
  in the Nether reached devices at the same coordinates in the Overworld, and two utility poles in different dimensions
  could be linked for a few blocks of cable. The distance between dimensions is infinite now, a starting pole in
  another dimension is forgotten, and so is a player's starting pole on logout. Test
  `dimensions_keep_wireless_and_poles_apart`.
- Auto Miner below y = 0 (1.12 never went there): each pipe segment's ghost id was its height, so the segment at
  y = -1 had the machine's own id and breaking it broke the miner. Pipe segments share one id now. The stacks waiting
  for room in the chest are saved and dropped when the miner is broken (1.12 lost them). Test `autominer_below_zero`.
- The Auto Miner mined anything but air, liquids, obsidian and bedrock, and with silk touch handed out spawners, budding
  amethyst and end portal frames as items. It leaves alone blocks with a destroy speed below 0, the
  `#minecraft:wither_immune` and `#minecraft:features_cannot_replace` blocks (spawners, trial spawners, vaults, chests,
  reinforced deepslate, command blocks) and budding amethyst: in the shaft they end it as bedrock does, around it they
  are skipped. A finished or waiting miner looks for work once a second (1.12: every tick, rescanning its whole layer).
  Test `autominer_refuses_unbreakable_blocks`.
- The Auto Miner's monitor: 1.12 drew an ore scanner's picture in the left part of its screen (needing an Ore Scanner in a
  hidden slot); 26.x shows four quarters (Baughn 2026-11-24): its stats in a frame (Y, pipes left, silk touch), XZ, the
  Ground Radar's slice at its mining height (48 m), and XY and YZ, the cone's cuts from the miner to bedrock with the pipe
  and the drill head marked; made every 5 s while a player is within 24 blocks. Test `ground_radar_miner_view`.
- The Hub's screen was a fixed picture (slot 3 on top, 0 right, 2 bottom, 1 left), which is the hub as seen on a
  wall, or on a floor by a player facing east. For a player facing south over a floor hub it was a quarter turn off:
  the left and right slots were the north and south sides, the top and bottom ones east and west (AdventurAgent). The
  screen now shows the hub as the player sees it when it opens (`sixnode/hub/HubSlots`): on a floor the top slot is
  the side the player faces and left is their left; on a ceiling the top is behind them (the view looking up); on a
  wall the top is up. The links are drawn between their slots, and an empty slot's tooltip names its side of the
  world. The device is unchanged (slot i is still edge `LRDU` i of the face, link ids as saved), so placed hubs keep
  their connections. Tests `HubSlotsTest`, `hub_slots_as_seen`.
- Cable routes to a device's pin at the edge of a block that stands alone (a three-channel logger on a pillar) found
  no way, though routes started at that pin came down the pillar's side: the router's end only took a cable arriving
  flat along the face, not one coming over the edge onto the pin. It now does, as a start may leave that way
  (Baughn 2026-11-18, #514; `CableAirCases.ToPinOnPillarCase`).
- The Still Pot's sight glass showed a liquid level in an empty pot (player report, Lashtear 2026-11-28): the level
  was painted into the glass's texture (the palette's `sightglass`), about four fifths full whatever the pot held, and
  the column base's level gauge had the same glass. Baughn 2026-11-28: do it properly. The glass is empty glass now and
  its liquid a part of its own (`level`), drawn to the real level: the pot publishes its liquid layers (each one's top
  as a share of its 32 B, as Jade's percent, and its main species' colour; water under oil shows as two) when one moves
  2 % (`oil/SightGlass`, `SightGlassRender`), the column base its residue under its crude, of its 12 B. Network only,
  nothing saved. `anim.Fill.draw` scaled a part about the block's middle instead of its origin (it read the origin
  from the .txt floats, where it never is), right only at scale 1: fixed with it, which also puts the Boiler's and
  Large Boiler's gauge columns on their feet at every level. GameTests `still_pot_sight_glass_*`.
- **In a block of several cables or pipes, Jade, the outline and breaking are on the one the crosshair is drawn over**
  (Lashtear, Baughn 2026-11-28: "Jade readings on multiple cables in one block sometimes seem to pick the wrong cable.
  Or pipe."). The pick was a test of the point where the crosshair's ray stopped, which is on the block's outline, 2
  voxels proud of every part: where two outlines overlapped the part laid last won, and seen at an angle the point
  was on the near cable's outline while the crosshair was over the far one. There were four copies of it (Jade and
  clicks, the outline, breaking, the breaking tool) that disagreed, and Jade's lines came for the part aimed at when
  the server was last asked. Now one pick by the line of sight (`VoxelPick`, docs/voxel-cables.md) for all of them;
  the server sends Jade every part's and device's lines and the client chooses (Baughn: option c, the network load
  is minimal), so the tooltip changes with the crosshair and matches the outline. Also fixed: a junction gave the
  arm nearest the block's corner, not the one looked at (`armNear` compared voxels with blocks). The point form used
  by code with no viewer (`partAt`) gives the nearest part, not the newest. Kits, the Toolbag's shears, valves and
  device placing pick what is clicked the same way (Jade shows while they are held), keeping the hit point for where
  on it; the client picks from the eye at the frame's partial tick. GameTests `voxel_pick_*`.
- A device in hand clicked on another device that doesn't use the click is placed beside it, as against any block
  (Lashtear 2026-11-28, todo #662: "Clicking a tank's top with an Iron Tank in hand doesn't stack it; I had to place
  against a helper block"). A device's block took every right-click, used or not, so the item never got its turn;
  sneaking skipped the block and worked. Now `TransparentNodeBlock.useItemOn` passes a transparent-node item on to its
  own placing when the node didn't use the click (`NodeBlockEntity.used`): on a tank's top or side the new tank stands
  there and joins its box. What the device uses comes first, as before: a wrench turn, a meter, a repair, a bucket, its
  screen; a click with the wrench key held never places (a device that can't turn says nothing); pipe tools (kits,
  valves, sensors) go to the item before the block. Other items (vanilla blocks too) are
  still swallowed by a device, and six-node blocks are unchanged (voxel blocks: next). GameTests `tank_on_tank_*`.
- A plain click on a voxel block with anything it has no use for goes on to the item (AdventurAgent on todo #891: a
  stone, a torch or an incubator clicked on a chiselled block did nothing without sneaking). Stone, machines and torches
  go in front of the face clicked, beside a cable or pipe too, by the game's own rules: a standing torch needs the
  middle of the face whole, a wall torch all of it. What the block uses comes first and never places anything: a
  device's screen or switch, the wrench key, a meter or a brush on a cable, an empty hand on a valve. The client knows
  the same rule (`VoxelNode.mayUse`), so food, a shield, a bucket and the other hand have their turn (a water bucket
  fills the block clicked, as a stair: voxel blocks hold water); on a device, a valve or a sensor it waits for the
  server (there a block is still placed, but food isn't eaten). GameTests `ordinary_items_on_voxel_blocks`,
  `clicks_a_voxel_block_uses`, `an_off_hand_torch_on_a_chiselled_block`, `buckets_on_voxel_blocks`.
- A bucket never empties over a node block or a machine's ghost block (`canBeReplaced(BlockState, Fluid)` in `NodeBlock`,
  `GhostBlock`): vanilla lets a fluid replace any block that isn't solid, so lava, oil or latex clicked in front of a
  cable destroyed it. The bucket stays full; water still waterlogs a node block. Flowing fluids ask something else (they
  wash away only tagged blocks) and never harmed them. GameTests `a_bucket_never_replaces_a_node_block`,
  `fluids_flow_past_node_blocks`.
- A stair, slab, fence or wall that comes back when its last cable goes, or its carving is filled, is as wet as the
  voxel block was then, not as when it was taken over (`VoxelNode.removeEmptyBlock`): water taken out came back, water
  added was lost. GameTest `a_stair_keeps_its_water_when_it_is_plain_again`.
- **The 230V Oil Pump no longer burns its cable** (lashtear 2026-12-07). It drew 4 kW on the 3 kW Medium Voltage Cable
  (1.2 x is its most), so at its rated voltage the cable overheated and burnt. Baughn: 1 kW, pumping a quarter as fast
  (same energy per mB); the 48V Oil Pump halved to 500 W (Baughn 2026-12-08, it ran its Low Voltage Cable at its full
  rated current). Lakes seep as before: their yardstick (`OilRecovery.pumpRate`) keeps the 4 kW it had.
  GameTests `oil_pump_rated_*` (each pump a minute at its rated voltage through its own tier's cable: neither burns,
  the cable stays under its warm limit, the pump draws its nominal power less the cable's drop).
  The **400V Oil Pump** (new, Baughn 2026-12-07) takes over the 4 kW rate on the High Voltage Cable (5 kW), in a heftier
  model (HV orange); recipe: the 230V pump with two more Advanced Electrical Motors, a piston, alloy plates and copper
  cable. `oil_pump_rated_400v`, `oil_pump_400v_four_times_230v`.
- **A steam riser's condensate runs back into its boiler** (Baughn 2026-12-08). A pipe standing on a device's top
  port (or coming down onto one, or one vessel on another) met it through one plain edge, so the steam rising through it
  held the condensate up until its head beat the ~0.2 bar the steam took: his Large Boiler's riser stood 62 % full
  and filling. Such a coupling, two point ports across a horizontal face, now carries the fluid core's counter-current
  exchange (`FluidWorld.EXCHANGE_PER_K`, 10 x its conductance): the upper side's liquid runs down while the lower's gas
  comes up, whatever the pressure flow does (~1.1 g/s on his riser, three times what its walls condense). Replayed
  from his plant's dump, the riser empties in about eight minutes instead of filling up and spilling into the turbine
  (`ReplayTest.boilerRiserDrainsThroughTheExchange`). GameTests `large_boiler_riser_drains_into_the_boiler` (under 1 %
  at three minutes; 38 % and filling without), `pipe_sealed_riser_drains_into_a_tank`. An upright valve (as far open as
  it is) and a junction's vertical arm pass it too (`pipe_sealed_riser_drains_through_a_valve`). It goes as water's
  viscosity over the liquid's, so thick oil and cold residue barely swap; a boiler's steam meter counts the steam going
  up, not that less the condensate coming back.

- A pipe adapter's stub was free: placing one laid half a block of iron pipe that dropped as a pipe kit when mined, so
  placing and breaking adapters made pipe from nothing (Baughn 2026-12-17). The stub now comes from an iron pipe kit
  the player carries (in creative it is free), as a valve's stub on a tank does (`pipe_adapter_costs_pipe`).

- A device's outlet vessel (DeviceOutlet: the oil pump's, the separator's, a machine's product tanks) had no wall: an
  oil pump's vessel that its pump drew to near vacuum chilled itself to 226 K by evaporating each lot's gasoline and
  natural gas, and nothing warmed it back. Its wall now trades heat with the air (DeviceOutlet.WALL_UA: 1 W/K, then
  0.25 from 2026-12-22, about a block of iron pipe), and it sits within a few kelvin of the air (Baughn 2026-12-21,
  `oil_pump_vessel_warms`). The cold vessel was also behind most of the refinery's fluid sub-steps. The solver's
  active set now handles those on its own (`ReplayTest.oilPumpOutletDrawnToVacuumTakesNoSubsteps`).

- The oil pump's discharge pump ran on the last film of crude in its vessel and drew the gas out with it, down to
  0.07 Pa, and on big refineries the solver still sub-stepped on every new lot (Incognito, 2026-12-22). A sealed
  vessel's pump now keeps a sump, as the steam cracker's butadiene pump did: about 2 % of the vessel, 160 of the oil
  pump's 8000 mB (`Vessels.SUMP`, now the fluid core's port band; it was `FluidNetwork.BAND`, five times as deep, so the
  butadiene sump shrinks from about 120 to 20 mB). The pump slows as the level nears the sump, by the most a 1 s
  background step could draw. The vessel now runs as warm as its crude, so its wall is lagged: a steam-flooded
  well's crude leaves the pump at about 72 C (`oil_flood_piped_hot`); its tank is about 17 K cooler than before, when
  the vessel, at -95 C, took heat out of the air for it (Baughn 2026-12-22, `oil_pump_keeps_sump`).

## Deferred

- Sound redesign: synthesize machine sound client-side from device state; one-shot sounds are still server packets.
- Modbus RTU: element ported, render and GUI not; registered without a creative entry while `Eln.modbusEnable` is false.
- Other languages: only the generated `en_us`; 1.12's 40+ `.lang` files to convert.
- Config: the rest of the 1.12 balancing values.
- In-game wiki guide (`wiki/Data.java` only collects descriptor groups), ore regeneration.
- Servo layer: larger platforms (curved tracks with round cabins, drive bus I/O, and `LinearServoDriveScreen` are now
  implemented). Other players and mobs riding a car are drawn by vanilla's interpolation,
  so they may trail the car by a tick or two; only the local player is carried in step with it.

## Open questions

- Should open, unloaded cables still burn from overvoltage (`BurnChainCases`' 1000 V case burns two)?
- Voxel cable conversion on load (`[cables] convertOnLoad`) is off until approved.
- `LampSupplyElement` (`sixnode/lampsupply`): `setWirelessName` registers the wireless name as a power channel
  (1.7.10 behaviour, listed as a bug to fix, unchanged).

## History and next steps

The 1.12 tree is `upstream/ports/1.12` (local `port-1.12`); this port lives on `develop` (it was `ports/26.3` until 2026-11-04). Phase Q (after
parity and Baughn's sign-off): port the age-series fork's features (github.com/age-series/ElectricalAge, ~654 commits
on 1.7.10) onto 26.x.

- Power Capacitor (six-node) leaks with RC 30 min, not 1.12's 33 h (Baughn 2026-10-28; config
  `capacitorBank.powerCapacitorLeakTauSeconds`, `GoldenCase.CHANGED`). With the compressor's four Dielectrics a sand (was
  one) a row of them would have been a cheap, non-wearing bulk store; batteries stay the only sensible one. Saved
  capacitors keep their charge and take the new leak on load. GameTest `power_capacitor_leaks_like_the_bank`.

- Oil lakes (todo #138, Baughn 2026-10-30, after Argon's review): new lakes are `oilLakes.sizeMultiplier` (2) times as
  big, all by depth (same footprint; the scale is saved in the lake's structure piece, 1 for older lakes). An oil lake
  refills by seepage lerped by its fill (Baughn 2026-11-11, "so it's easier to tell what's going on"): none when full,
  rising linearly to `oilLakes.seepMaxShare` (25 %) of a 4 kW (400V) oil pump's nominal rate (~7.8 mB/s; the 230V pump's until it went to 1 kW on 2026-12-07) at `seepFullAt` (25 %)
  full and below. (Until 2026-11-11: 18 % below a 20 % tail, refilling only up to the tail; the new config keys keep the
  old defaults out of existing configs.) The seepage goes into the lake (Baughn 2026-11-08: more pumps don't mean more
  oil), caught up lazily by game time in closed form (`seep_time` per lake in `eln:oil_recovery`), so a lake left alone
  refills, ever more slowly, towards full. Surface ponds (`oil-pond:`) don't refill (Baughn 2026-11-08). GameTest
  `oil_lake_refills_by_fill`. Steam pushed down a second well casing through the Steam Injection Wellhead
  (`eln:transparent_node@5200`, new; above the casing's head of crude, ~0.08 bar a block) pays for crude at
  `steamKgPerBucket` (0.2 kg), which raises the seepage by the same lerp to `seepSteamShare` (100 %) of a 4 kW pump's rate
  (credit per lake in SavedData `eln:oil_recovery`, at most a pump tank's worth). Water lakes still run dry. Residue is a
  fuel for the fuel heat furnace (~41.7 MJ/l); heavy oil already was. GameTests `oil_lake_seepage`, `oil_lake_steam`,
  `oil_lake_weak_steam`, `oil_heavy_cuts_burn`, `oil_lake_sizes`.
  The steam stays in the lake (Baughn 2026-12-21, not a fully physical process; `heat`, `water`, `steam_k`, `heat_time` per lake in
  `eln:oil_recovery`, absent in older saves): its enthalpy above the ambient goes into a heat bank that falls to 1/e
  in 10 min (`OilRecovery.HEAT_TAU_S`), tick by tick, into the lake's pumps drawing then (each what warms its crude to the cap, the next the rest) and to the rock past that;
  its water less the crude it paid for (~2 B a bucket of crude at 0.2 kg) into a water bank. The lake's pumps bring
  that water up with their crude (`waterPerCrude` of it while the bank lasts, lifting it too, so a pump gets ~25 % less
  crude for its power), both at the ambient plus the heat given out in them, at most 90 C and the steam's temperature
  (`OilRecovery.produced`; `DeviceOutlet.made(fluid, mB, kelvin)`). Warm crude flows far more easily. Jade on the pump
  and the wellhead shows the banks ("steam heat 346 kJ, water 1.0 B"). GameTest `oil_lake_steam`.

- Safety valve and pipe sensor (board #44, Baughn 2026-10-30): drawn to the pipe they sit on as drawn (iron 1 px,
  alloy 1.5 px), not the old 4-voxel pipe: they stand on it from its axis (they floated half a voxel above the thin
  pipes), half the old size on iron, a little more on alloy, the old size on the large alloy pipe. The cap and the dial
  are stacked on the body and stem; the safety valve's cap used to end in the body's top plane and z-fought. Hitboxes
  are unchanged. VoxelGeometry is built on the checked model library (docs/cad.md); everything else draws exactly as
  before (VoxelGeometryCadTest).

- Bikes (board #44, Baughn 2026-10-30): the battery stands on the down tube's drawn surface on both bikes (it floated
  0.3 px over the bike's tube and nearly met the terrain bike's fatter one); it stays in the BASE group, so the frame
  dye doesn't tint its stripe. Its green stripe is now one row of texels round its sides and ends, the same row on
  every side face, so it meets at the edges (the old one was painted across the region without regard to the box's
  unwrap, half on the top). Vanilla 26.x doesn't truncate fractional box sizes in the unwrap (`ModelPart.Cube` takes
  them as floats; only the texture corner is an int), but a fractional face edge falls inside a texel, which then shows
  on both faces. The bike is built from BikeShape's solids (docs/cad.md) and draws exactly as before otherwise
  (BikeModelCadTest); the texture is painted by BikeTexture (`./gradlew bikeTexture`), its noise reseeded.

- Z-fights the checker found (board #44, Baughn 2026-10-30), fixed with the least change to the look:
  - cable bends, tees and crosses: a cable box is cut back where an earlier one in the block covers its whole
    cross-section, so their tops no longer overlap (the texture is unchanged: it's mapped by position);
  - a pipe ending under a pipe adapter draws no flange or end cap of its own there (they lay in the adapter's face);
  - two bends of a large pipe close together: the later fitting ring is turned half a side (12-sided, 15°);
  - bikes: every other rim segment narrower (0.1 px a side; the terrain tyre's 0.2, clear of its knobs), the seat stays
    0.1 px further in than the chain stays, the top tube 1.3 px instead of 1.5, the saddle's rear box 0.1 px lower on
    top and higher underneath.

- Bikes, joined up (board #44, Baughn 2026-10-30: every piece attached through a real cross-section, checked by
  Checker.connectivity): a fork crown under the head tube holds the blades' tops (they met the head tube beside it,
  18 % of their section); the pedals run through the cranks' ends (they hung off the side, 28 %); the stem's top goes
  0.3 px into the bars (45 %, hidden); the rack braces sit at x 1.4 instead of 1.9, ending inside the seat stays (they
  touched the stays' sides, 26 %). The voxel parts needed nothing.

- Signal processor programs (Baughn 2026-10-30, board #45): the expression may be a program, `name = expression`
  lines (or ;-separated statements) and a last line with the output; an old single expression is still the output line
  (= in it is still "equals"). Components are computed once a tick in order, definition before use; a stateful function
  in one keeps one state, saved under the component's name (the output's keeps the old "equation" keys). Cost: each
  line's operators once, paid in cheap chips, ceil(N / 4); the slot takes cheap chips only, and a processor saved with
  redstone loads with ceil(count / 4) chips. Programs are capped at 4096 characters and 40 lines; the server refuses
  bigger ones. `rs` now steps once a tick in its process (it stepped when read: never inside an if's branch not taken).
  Tests `ProgramTest`, GameTest `wp9c signal processor`.
- Data logger history (Baughn 2026-10-30, board #45): the logger records the input's mean every tick, whatever its
  period, into `LogStore`: the last 51 s tick by tick, then buckets of 0.2, 0.8, 3.2, 12.8 and 51.2 s keeping
  minimum, maximum and mean (up to about 7 h), as half-floats of the signal (0..1). The period only chooses the view,
  so changing it no longer wipes the log (0.5 s -> 5 s -> 0.5 s shows the same fine data); nor do scale and unit,
  which are per channel now and only change the drawing. The graph shows each point's range as a band, so short
  spikes survive a long period. 1.12 kept one byte per sample, shifted the whole array on every write and cleared
  on a period change. Clients get the 256 points of the view when they start tracking a logger or the period
  changes, then one point (6 bytes a channel) as each is due. Old saves and prints are converted (only the last
  ~7 h of an old log fit). Tests `LogStoreTest`, `LogAxesTest`, GameTest `wp9c data logger`.
- Loggers in the world (Baughn 2026-10-31): the graph on a logger's screen (data loggers, the tilted terminal, the
  processor's tiny screen) is a small texture painted when a point comes (`LogTexture`, 128 px wide), drawn like the
  screen's graph: newest on the right, a faint band for each point's range, a 1 px line for its mean (the 1.12 strips
  were thick and z-fought with themselves). The tilted terminal's inputs move to the next edge with shift + the wrench
  key (C) on a right-click (C alone turns the logger), saved as `pinTurn`; its terminal strip is drawn there. The
  processor's Apply is Save, red while the text differs from what the processor holds; the channel buttons are
  labelled Edit. Terminals reach 0.1 px past the block's edge so a cable knuckle in the corner (a floor cable turning
  up a wall to a wall-mounted device) lies inside them; `CableEnds` checks it when the models are made.
- Signal processor model (Baughn 2026-10-30, board #45: "DIN rails in a cupboard with arithmetic modules"): an open
  cupboard with three DIN rails; a module appears per cheap chip's worth inserted, up to 3 x 6, each face a little
  different, the logger's screen across the top. The slot takes 64 cheap chips, or Advanced Chips worth 8 cheap chips
  each, up to 8 (the same 64 cheap chips' worth; `ElnSlot` asks the container for a per-item cap). No coloured pin
  stubs: the brass terminals meet the cables. Its terminals reach the block's edge over the cable's end and are left out of its box.
- Terminals meet the cables (Baughn: "zoom in on the connectors: a gap"): the loggers' and the processor's terminals
  sit on the face and reach the block's edge, covering a signal cable's 1 x 1 px end either way round; the model build
  checks it (`CableEnds`).
- Tilted Terminal Logger (Baughn 2026-10-30, board #45): a three-channel logger (same pins and screen code) whose
  screen leans back 45 degrees (cad `TiltedTerminal`); placed on a floor or table it is a desk terminal, high on a
  wall (its front down) it leans out and down, hung from a ceiling (side YP; the model upside down, the graph turned
  half round so it reads) it faces a player about three blocks below. Recipe: a Three-Channel Data Logger, a glass pane and an iron ingot (shapeless). GameTest
  `wp9c tilted terminal logger`.
- Three-Channel Data Logger (Baughn 2026-10-30, board #45): a data logger and two cheap chips (shapeless). Its own
  model (cad `FieldLogger`: a field logger with a front screen and a handle), three inputs A, B, C: in a voxel block
  three pins on its back edge at 4, 8 and 12 voxels (`edgePins`), coloured terminals; in a plain block the back, left
  and right edges. Its screen has the graph modes and per-channel scale and unit tabs. GameTest
  `wp9c three-channel data logger` (three cables, three sources, each channel its own).
- Field bus channels (Baughn 2026-11-01, after named channels with a cap of 64 were built): a bus has exactly 16
  channels, one per Minecraft dye colour, numbered as Minecraft numbers its dyes, 0 white .. 15 black, and named as it
  names them (`BusChannel`, held to `DyeColor` by `BusChannelTest`). No names, no cap, no "bus full": every channel is
  always carried, and a device's claims only mark channels in use for Jade. EA's brushes and wire colours number the
  dyes the other way round (1.12's dye damage, 0 black .. 15 white), so a brush's colour b is channel 15 - b
  (`BusChannel.fromBrush`). Wherever a channel's colour shows, its number and name go with it (Baughn: the colours
  aren't colourblind-safe): screens show a swatch beside a button labelled `3 light_blue`, Jade on a bus cable lists
  the channels in use as `3 light_blue  12.5V` with writer clashes, Jade on a module lists `Terminal 5: 3 light_blue,
  in 30V`. The pins themselves carry no number tag yet. Tests `BusNetTest`, `BusNetPropertyTest`, `BusChannelTest`,
  GameTest `bus_cable_across_blocks`.
- Field bus packets (Baughn 2026-11-05: the bus becomes an RS485 bus). A packet is `[target][source][type][payload]`
  (`Packet`, `PacketType`): target 0 is a broadcast, 1..16 the colour channels (dye id + 1), 17..255 devices; source
  is the sender's address. Each type has a fixed payload (an index byte, a float, or both): 1 signal, 2 press,
  3 power, 4 write, 5 read, 6 reply, 7 fault, 8 arrive; `Packet.decode` drops unknown types and wrong lengths. What
  ports send in a tick is delivered at the start of the next (`Bus.swap`), ordered by source, then by order of
  sending, at most `Bus.CAP` (64) a bus a tick; the rest are dropped and counted (Jade on the cable: `Packets`). A
  packet reaches every listening port it is for except its sender: a broadcast all of them, a channel's the ports
  claiming that channel, a device's the port with that address (`BusPort.setAddress`, 17..255 only). Packets wait in
  a port's inbox (64, oldest dropped first; a port may also listen in on everything, `BusPort.tap`, for Bus Monitor) until polled, so a device needn't run every tick; packets still queued
  move with their sender when the bus is rebuilt. Tests `PacketTest`, `BusNetPropertyTest`.
  Colour channels are held levels set by signal packets, and the last write wins (Baughn 2026-11-05; it was the
  highest of each tick's writes, cleared every tick). Writers (Bus I/O terminals, signal processors, `MachineBus`)
  still write every tick, but `BusPort.write` sends a signal only on a change of 1e-4 (5 mV) or more, onto or off 0
  or 1, or when asked again; a port holds the channels it writes, and a tick without a write lets go: then the other
  holders send theirs again, or the channel falls to 0. A dropped signal is sent again, and every writer sends again
  on a rebuilt bus. Tests `BusNetTest`, GameTest `bus_module_last_writer_wins` (was `bus_module_highest_writer_wins`).
  Jade on a bus cable lists the device addresses on the bus (`Devices: 17, 30 (2x, DUPLICATE)`). A Bus I/O Module's
  terminal pins wear their channel's dye, so tuning one in the screen recolours the module (Baughn); unused ones stay
  signal-cable white.
- Addressable Button and Addressable Light (RS485 bus devices, Baughn 2026-11-05; `sixnode/busdevice`, ids
  `2 + (117 << 6)` and `3 + (117 << 6)`): a bus pin on the front edge in a voxel block (none in a plain block), and an
  address, 17..255, set in a small screen (`gui/bus_address.json`, NBT `addr`; anything else means none). The button
  wears the Signal Button's model: a click sends `press` (index 0) to every device from its address, and its lamp shows
  the last `power` sent to it (over half: lit, NBT `lit`); sneaking opens its screen, as the wrench turns it. The light
  wears the LED vuMeter's model and shines as bright as the last `power` sent to it, block light up to 7 (NBT `level`).
  Recipes: the Signal Button or LED vuMeter, a cheap chip and Field Bus Cable, shapeless. GameTests `bus_device_*`.
- Bus I/O Module (the field bus, `mods.eln.bus`; Baughn: 9 terminals), id `1 + (117 << 6)` beside the Modbus RTU,
  whose model it wears without the door (a proper model later). On a face, its front edge takes Field Bus Cable; its
  left, back and right edges hold three signal terminals each, numbered 1 to 9 round from the bus edge, pins 4 voxels
  apart (`edgePins`). Each terminal: unused or a colour channel, and in (its wire's level onto the bus every tick)
  or out (the bus drives its wire, a gate output). In its screen a button per terminal steps through unused, 0 white
  .. 15 black (shift-click steps back). An EA brush used on the module tunes the terminal nearest the click (each
  terminal's point is its pin's root, `terminalAt`) to the brush's colour, using paint only for a change, and says
  the terminal's channel by number and name. In a plain six-node block there is no bus cable, and each signal edge
  connects only its middle terminal (2, 5, 8), and only those are tuned by a brush. NBT `t<n>bus`, `t<n>out`. Recipe: a signal processor's with Field
  Bus Cable on top. GameTests `bus_module_*`.
- Signal processor on the field bus (Baughn: the bus is to make signal logic denser). In a voxel block's face slot its
  output edge has two terminals: the output in the middle (as before) and a bus pin 4 voxels toward `front.left()`
  (`edgePins`, `BUS_OFFSET`); a plain six-node block, or an off-centre slot, has no bus pin. Programs read a channel
  as `bus.<dye name>` anywhere a name may stand (`pump = bus.light_blue < 0.3`) and write one with a definition line
  `bus.<dye name> = expression` (`bus.red = rs(A, B)`); the 16 names are Minecraft's (`white`, `orange`, `magenta`,
  `light_blue`, `yellow`, `lime`, `pink`, `gray`, `light_gray`, `cyan`, `purple`, `blue`, `brown`, `green`, `red`,
  `black`). A read is always the bus's level as the tick began, also for a
  channel the program writes, so `bus.lime = bus.lime + 0.1` is a counter with a tick's delay, not a cycle. The last line
  may be a bus definition (only a bus definition is a definition there): the program then has no output expression
  and the output wire gives 0 V. Any other `bus.x` is a compile error that lists the 16 names, and so is a channel
  written twice. The channels read and written are claimed; writes go out once
  a tick (a slow process, after the circuit), only while the processor has its chips; a non-finite value writes 0.
  The editor colours `bus.` names, accepts them as the processor does, says a channel's number and name on hover,
  and lists the 16 in the reference's "Field bus" category. Old programs are unchanged. Tests `ProgramTest`, `SpLanguageTest`, GameTests `bus_sp_*`.
- Data loggers on the field bus: in a voxel block every data logger (one or three channels, the tilted terminal)
  has a bus pin in the middle of a free edge, the first clockwise from its inputs' edge that isn't its front
  (`busEdge`; it follows the tilted terminal's turn). A channel may record a bus channel instead of its wire: a
  "Bus channel" picker under the unit, for the selected channel, a swatch and a button that steps through unused
  (the wire, as before) and the 16 colours. A plain block has no bus pin: the picker is hidden there and every
  channel records its wire. NBT `busc<n>`. GameTest `bus_logger_channel`.
- Signal processor logger and defaults (Baughn 2026-10-30, board #45): a program may give an input a default,
  `A = 0.5` on a definition line (a constant, once per input, free), read while no cable is connected to it. The
  processor carries a four-channel logger (A, B, C as the program reads them, and the output) in its screen's left
  pane, with lines, stacked-area and lane modes, and draws the A/B/C/out graph on a tiny screen on its new model
  (cad `SignalProcessor`, no door). Loggers send their graph only to watchers: a client asks while it can see it
  (screen open, or within 32 blocks for the data logger, 6 for the processor's tiny screen) and repeats every second;
  the whole graph when watching starts or the period changes, then one point (6 bytes a channel) as each is due.
  Units are free text (10 characters, sanitized); older saves and prints keep theirs as a symbol. GameTests
  `wp9c signal processor`, `wp9c data logger`.
- Signal processor operators (Baughn 2026-10-30, board #45): `^` is power (right to left), `==` and `!=` compare
  values within 0.01, `>=` `<=` are new, `&` `|` `!` are on/off at 0.5, in the usual order (^, * /, + -, comparisons,
  !, &, |). 1.12: `=` and `^` compared as on/off, `!a` was 1 - a, and = ^ & | shared one level read left to right.
  `rs` switches at 0.5 (1.12: 0.6; old programs are not rewritten for it: the difference only shows for inputs between
  0.5 and 0.6). The 7-argument `pid` holds its integral within lo..hi (1.12: always 0..1, a bug). Programs saved at
  `programVersion` 1 or older are rewritten once on load to do the same (`ProgramUpgrade`: `a = b` to
  `(a > 0.5) == (b > 0.5)`, `a ^ b` to `!=` likewise, `!a` to `1 - a`, brackets where the order differs; a statement
  that reads the same keeps its text). A rewritten line may cost more chips (the added comparisons). Stateful
  functions' saved state is numbered in text order now (1.12: the order its reducer made them) and renumbered on load.
  The compiler is a recursive descent parser (`Equation.Parser`); 1.12's reducer stays only to tell that old order.
  Tests `ProgramUpgradeTest` (old programs read the same after the rewrite, over many inputs), `ProgramTest`.
- Signal processor functions (Baughn 2026-10-30, board #45): `rs(set, reset)` and `rc(x, tau)` (1.12: `rs(reset, set)`,
  `rc(tau, x)`). A processor saves `programVersion`; one saved without it has its program rewritten once on load
  (`ProgramUpgrade`: the two arguments of every rs and rc call swap, so it does the same). Also fixed: `derivate`
  reads 0 on its first step (1.12: x / dt, a spike); `ramp` holds at a period of 0 or below (1.12 ran backwards or to
  NaN); `batteryCharge` stops at 1 (1.12 went past it between the full voltage and 1.5). Tests `ProgramUpgradeTest`,
  GameTest `wp9c signal processor`.
- Signal processor screen (Baughn 2026-10-30, board #45): a code editor (colours for A red, B blue, C green, names,
  functions, numbers, comments; a rule above the output line; problems underlined with their message on hover; undo,
  clipboard, scrolling) instead of the one-line field, a quick reference of the functions beside it (click to insert),
  and the chips needed or the first problem shown as you type; Apply sends the program. Inputs A, B and C always
  connect, whether or not the program reads them (1.12 offered only the ones it read). GameTest `wp9c signal processor`.
- **Wire colour care toggle removed** (Baughn 2026-11-21: obsolete). The wrench no longer toggles whether a six-node
  cable joins only wires of its own colour; a placed cable keeps the setting it saved, so existing networks are unchanged.
- **Pole spans need a line of sight** (2026-11-21, AdventurAgent: a span went straight through a stone wall). 1.12's
  `validLOS` was a stub that always said yes. `GridElement.lineOfSight` now walks the straight line between each pair
  of cable points and refuses a span when a block that collides is in the way (the two poles and their ghosts don't
  count; the sag isn't checked; unloaded chunks count as clear). Spans strung before stay. `wp11_pole_span_needs_line_of_sight`.
- **48V/230V heat turbines removed from the code** (Baughn 2026-11-23: uncraftable since 2026-10-14, none exist on the
  server). Gone: `transparentnode/turbine`, its models (`turbineb`, `turbinebblue`), sounds, icons and the
  `heatTurbinePowerFactor` static. Their ids `eln:transparent_node@257` / `@264` (group 4, sub-ids 1 and 8) and registry
  names `50v_turbine` / `200v_turbine` stay in `eln-ids.json` and are never reused. A saved turbine node becomes a kept
  orphan (persistence.md); a leftover block or item stack of them is dropped by vanilla as an unknown registry entry.
  GameTests `wp10b removed heat turbine 50v_turbine` / `200v_turbine` (replace `wp10b turbine`).
- Pipe valves pass what stands at their own place in the run (Baughn 2026-11-24: "unrealistic plumbing"): on a level
  run the bottom of the bore at the valve, so liquid along the bottom goes through; on an upright run the valve's own
  height. They drew half way up each piece of pipe before and after them (since valves came in, 2026-10-18), so a run
  with a riser before the valve had to fill half full before a drop passed. Existing builds: a valve on a level line
  now passes condensate lying in the line (a steam line's valve passes its condensate first, as a real one would).
  `pipe_valve_passes_liquid_at_its_place`.
- A tank's high side flange draws at its own height, its centre (Baughn 2026-11-24: "unrealistic plumbing"); it drew at
  its top edge (1dd694ee9, 2026-11-10: "gas rises to its top"), so liquid piped into it stood in the pipe. It still gives
  gas until the liquid reaches it. Existing builds: a tank's high flange now gives liquid once the tank is 75 % full (was
  81 %), and liquid piped into it runs in down to its centre. The low flange keeps its bottom edge.
  `tank_high_flange_takes_liquid`.
- **Valves and their pipes, valves and their cables (Lashtear 2026-11-28).** Taking a valve out joins the two pipes it
  stood between into one again (`VoxelNode.mergePipesAt`; fitting a valve on a cut an older world still has mends it
  first). At that milestone a control valve or fitted sensor linked to one signal cable, the nearest to the line from it
  to the floor (`VoxelNode.fittingCable`), not to every signal cable in the block, which shorted cables passing through
  together; fitting pins (plan #653, 2026-11-28/29) superseded that for pinned fittings, leaving `fittingCable` as the
  fallback for old pinless fittings.
  GameTest `pipe_valve_refit_and_one_cable`.
- **Kits are crafted one unit a slot, and merge wherever they meet (Lashtear, Baughn 2026-11-28).** The kit recipes
  (`KitRecipes.use`) counted whole stacks and took all but the grid's one-per-slot in an `ItemCraftedEvent` listener that
  only ran for a vanilla `CraftingContainer`: AE2's crafting terminal (and anything else that crafts) made the full kit
  from one unit a slot. Now a craft takes one unit from every slot and makes that much (iron pipe: two slots a block;
  nothing if the slots don't make whole blocks or the kit has no room), in every container; the listener is gone.
  Whole stacks go in by clicking them onto a kit. Kits of a kind merge through `KitItem.pour`: in a player's inventory
  once a second (the held kit takes the others), in the Toolbag as it changes, on shift-click toward slots holding a
  kit (`KitMoveMixin` on `AbstractContainerMenu.moveItemStackTo`, all or nothing), in other containers' slots as they
  close (plain containers, and Sophisticated storage slots by class name), kit clicked on kit, and on pickup. To split a kit for someone, throw the crafted one. GameTests `cable_kits`, `pipe_kit_crafting`.
  A kit lying in a crafting grid is never filled in place (by a stack or kit clicked on it, or a shift-click toward
  it): until 2026-11-28 a kit one block short beside a stack of cable, topped up in the grid by a click, left the old
  result standing, and taking it doubled the stack (`ResultSlot.onTake` falls back to the live grid stacks when no
  recipe matches). `KitItem.owned`; GameTest `pipe_kit_crafting`.
  Overhead cable merges the same way (Baughn 2026-11-28): `OverheadCableItem` is a `Pourable`, as kits are, and its
  own pickup and click merges are gone. GameTest `overhead_cable_merges_on_pickup`.
- **A model part's origin reads as its .txt says** (2026-11-28, Baughn: fix it for all). `Obj3DPart.getFloat("originX/Y/Z")`
  gave 0 for every part (the parser kept the origins apart from the other floats). What placed itself by a non-zero
  origin was off and is right now: the boilers' gauge columns (right only at half; the Large Boiler's stood above
  its glass when full), the oil separator's basin level (a near-empty basin's film floated over its floor), and the
  macerator's sinking piece (it sank through the rolls; it now starts higher on the 48V, whose rolls stand higher,
  and ends just over the axis on both). The plate machine's rolls and the shaft rotors have their origins at 0 and
  are unchanged.
- Pipe sizes and kit stock (Baughn 2026-12-05, the pipe bender). Pipes and junctions carry a PipeSpec (size 0.5..2 or
  XL, iron or alloy, standard or light wall) instead of a tier; the old three keep their numbers. Pipe kits hold stock
  of one metal (voxels of size-1 pipe) and lay the size and wall set on them; old kits keep what they held. Saves: pipes
  and junctions add "size"/"alloy"/"light" only for a new size ("tier" stays the nearest old kind); pipe kits add
  "pipeStock" (stock format), "pipeSize", "pipeLight".
- Pipe benders (new, Baughn 2026-12-06, option A; `transparentnode/pipebender`): the wire drawers' twin for pipe. A
  48V (iron, up to size 1.25) and a 230V machine (iron and alloy, every size and XL) bend plates into a kit of a set
  size, wall and length at a third less metal than by hand. See content.md. Alloy pipe now comes only from the 230V
  machine: the alloy plates' hand recipe for pipe kits is gone, and alloy plates no longer click into a kit; iron's
  stays for bootstrapping (Baughn). Unrolling a kit gives a plate for what a plate puts in on the bender, either metal.
- Transporter destinations (Baughn 2026-12-06: a list like Waystones, and coordinates). The typed destination name is
  gone: the screen lists every other transporter in the dimension (nearest first, with distance and energy for what
  stands in the booth), and a last row jumps to the X/Y/Z typed below it. A jump to coordinates is off by a Gaussian
  with sigma = 10 % of the distance on x and z, and on y min(a third of the climb, 1 % of the distance) (Baughn), then
  lands on the nearest safe ground in that column
  (`TeleportLanding`: no lava, fire or cobweb, head out of liquid, a sturdy floor or water); with none after eight
  tries (one a tick) the trip is called off. Under a roof (the Nether) the search stays below it. The power-failure
  scatter (up to 1000 blocks, 1.12) lands on safe ground too, or leaves the entity in the booth. Same energy as a transporter trip, same dimension only. Names may repeat now (a target
  is a transporter's floor). The screen shows why a start failed. Saves: "targetKind" and "targetX/Y/Z"; an old
  "targetName" becomes the one transporter of that name once it is loaded.
- Electrical solver audit (2026-12-21, checked by the Lean specs in `spec/MnaSpec`; tests `MnaSpecAuditTest`,
  `PvCurveTest`). 1.12's versions of these were wrong: a transformer's new ratio (a variable transformer's tap, a pole's
  fitted transformer) waited for something else to rebuild the circuit, and now applies on the next step; a power source at
  0 W on a bus below 0 V shorted it to ground, and now floats; the droop law of generators gave NaN on a bus without
  resistance; the coupling between split circuits lost its digits on high-voltage lines; a link between two nodes of one
  circuit of over 100 states could be cut into a delay; a diode at the end of a cable run could conduct backwards for a step.
  A panel's and a charge controller's two terminals are solved as one port, so a circuit without ground settles at once.
- Fuel and latex can be poured out (Baughn 2026-12-25; content.md, Oil). The column's cuts and latex had buckets but no
  block (1.12's too), so their buckets did nothing on the ground. New blocks `eln:gasoline`, `diesel`, `heavyoil`,
  `residue`, `latex`. Crude's block changes: it stops at water, lava and fire (it washed fires out), and poured crude burns: any beside
  lava in an old world lights when something beside it changes.
  Vanilla's fire never uses up a liquid, so the blocks do it (`FuelBlock.onCaughtFire`), and NeoForge asks "does fire
  spread to it" where a fire wants to know if it may stay, so heavy oil and residue answer for themselves (`isFlammable`).
- A burst tank, boiler, pot, furnace, Tank Minecart or pressure tank car spills its liquid (Baughn 2026-12-25; content.md, Oil);
  before, it was gone. Its blast changes too: it counted all of the oil's heat over 0 C, so a cold 3 x 3 x 3 box of gasoline or
  residue went off at TNT's 4.0; now only what flashes to vapour counts, and it bursts at the least strength, 1.0. Hot water,
  gasoline and crude well over their boiling points are as strong as before.
