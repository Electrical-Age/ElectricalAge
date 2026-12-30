# Rendering

Client rendering of the 26.x port: the GL11 recording facade, block-entity renderers, OBJ models, items, burnt
look, cables, client sounds, X-ray scanner, HUD and probe compat. Wiring is in `client/ElnClient.java`.

## Pipeline (one device, one frame)

Decision (P3 plan): port 1.12's immediate-mode GL code mechanically onto a recorder first; bake into chunk meshes
only where measurements demand it. No raw GL anywhere, so OpenGL and Vulkan backends render identically.

```
BER.extractRenderState  copy element render refs (SixNodeRender: renders[6]; TransparentNodeRender: render)
BER.submit -> GlSubmit.openBlock(poseStack)       GlFrame.openBlock(pose, normal): frame becomes "current"; the pose's
                                                    translation is added to every vertex, not put in the matrix stack
   ChunkBake.attach(frame, blockEntity)             the chunk may draw this device's unchanging parts (below)
   1.12 draw code: render.draw() -> descriptor.draw() -> Obj3DPart.draw() / CableRender / GL11.glXxx
   mods.eln.gl.GL11 (static facade) -> GlFrame state machine: matrix stack, colour, texture, flags
   vertices transformed into pose space, grouped into Batch by Key(texture, blend, cull, fullBright, lit)
GlFrame.close()                                     current = DISCARD (stray GL11 calls do nothing)
GlSubmit.submit(frame, pose, collector, light)      per batch: collector.submitCustomGeometry(ElnPipelines.type(key, tex))
   extras: GlFrame.Text -> collector.submitText; ItemStack -> ItemStackRenderState (items on machines); GlFrame.FlatItem -> the FIXED (item-frame) view, lying flat at the matrix (UtilsClient.drawFlatItem: the battery charger's batteries, scaled to their cubicles and thickened 4x; Baughn 2026-10-28)
```

| Class | Side | Role |
|---|---|---|
| `src/main/java/mods/eln/gl/GL11.java` | both (server-safe) | the GL 1.1 subset EA uses: matrices, colour, normals, UVs, glBegin/glEnd (all polygon modes -> quads; lines -> LINES batches), enable/disable TEXTURE_2D/LIGHTING/BLEND/CULL_FACE, blend funcs, display lists, push/pop attrib, `bindTexture(Identifier)`, lightmap override = full-bright |
| `src/main/java/mods/eln/gl/GlFrame.java` | client, render thread only | recorder; `Key`, `Blend {NONE, ALPHA, ADDITIVE, ASH, LINES}`, `Text`, `Extra`; display lists compiled once into list-space quads and transformed on call; batch pool reset per frame by `beginRenderFrame()` |
| `src/main/java/mods/eln/client/render/GlSubmit.java` | client | frame -> custom geometry; extras submitted from a copy (an EA item drawn inside a frame reopens the shared frame) |
| `src/main/java/mods/eln/client/render/ElnPipelines.java` | client | 16 entity pipelines `eln:pipeline/node_{cull,nocull}_{lit,unlit}_{opaque,alpha,additive,ash}`: alpha cutout 0.1, unlit = `NO_CARDINAL_LIGHTING`, additive halos without depth write, ash = burnt overlay (alpha blending without depth writes); RenderTypes memoised per pipeline+texture; blended types get OIT pipelines; registered via `RegisterRenderPipelinesEvent` |
| `src/main/java/mods/eln/client/render/ElnRenderErrors.java` | client | a throwing render is logged once per kind+message, not every frame |
| `src/main/java/mods/eln/misc/UtilsClient.java` | both (server-safe) | 1.12 drawing helpers on the shim; client lookups (player, light, pause) through `UtilsClient.hooks`, set by `ElnClient.ClientHooks` |
| `src/main/java/mods/eln/client/FrameTime.java` | client | `RenderFrameEvent.Pre`: `GlFrame.beginRenderFrame()`, `clientRefresh(deltaT)` on every `NodeBlockEntity.clientList` entry (deltaT capped 0.1 s, 0 when paused), `LoopedSoundPlayer.update` |

## Block-entity renderers and render objects

- BERs and entity renderers registered in `ElnClient` (`EntityRenderersEvent.RegisterRenderers`): `SixNodeRender` for `SIX_NODE_ENTITY` and `VOXEL_NODE_ENTITY` (hosted elements only; `shouldRender` false without elements), `TransparentNodeRender` for `TRANSPARENT_NODE_ENTITY`, `ReplicatorRenderer` for the replicator, `BikeRenderer` for `ELECTRIC_BIKE_ENTITY` and `TERRAIN_BIKE_ENTITY`, `QuadRenderer` for `QUADCOPTER_ENTITY`, and `MinecartRenderer` for `IRON_TANK_MINECART_ENTITY` and `ALLOY_TANK_MINECART_ENTITY`.
- `SixNodeRender` rotates per face (`Direction.glRotateXnRef`, then `-0.5` x) and calls each `SixNodeElementRender.draw()`.
- Render objects: `node/six/SixNodeElementRender.java`, `node/transparent/TransparentNodeElementRender.java`. Created on the client when the publish/description packet names a new element id, through `node/ElnRenders.java` factories; the factories are registered in `client/ClientRenders.java` (by descriptor class, closest superclass wins, or `sixByElement` for shared descriptor classes). A descriptor without a factory draws nothing.
- Render classes are server-safe (the BE holds them and the BE class loads on the server); no client imports in them.
- Extract/submit caveat: `submit` reads the render objects live (not a snapshot). Fine while extract and submit share the render thread in one frame; if submit moves threads, render state must snapshot what `draw()` reads.
- `node/voxel` parts are not drawn per frame: `client/render/VoxelModel.java` bakes them into the chunk mesh (blockstate model type `eln:voxel_node`). See voxel-cables.md.
- The FE exporter blocks use CAD-generated baked block models (`build/generated/cad/assets/eln/models/block/energy_converter_{lvu,mvu,hvu}.json`, `neoforge:obj`, `Converter::models`); their render object only carries GUI values. `Headlamp`, `TankCartParts` and `Chimney` (its sections) also generate `BlockModel`s (`docs/cad.md`).
- Outlines: `client/render/KitOutline.java` (cable kit preview from the server's `KitPreview`), `client/render/ChiselOutline.java` (the chisel's brush box, size and shape, computed on the client from `ChiselItem.brushBox` / `ChiselBrush.box`, the same geometry as carving), both on `ExtractBlockOutlineRenderStateEvent`.

## OBJ models

- Source: `src/main/resources/assets/eln/model/<name>/<name>.obj` (+ `.mtl`, `.txt` properties, textures in the same folder). List of models: `assets/eln/model/index.txt`, generated by `script/gen_model_index.py` (the jar can't be scanned under the module system). Missing index = no models (logged).
- `misc/Obj3DFolder.loadAllElnModels()` runs in the `Eln` ctor on both sides: servers need geometry too (e.g. `Utils.getSixNodePinDistance` in descriptor ctors). `misc/Obj3D.java` parses parts (`Obj3DPart`); drawing compiles each face group into a display list lazily at first draw. The renderer only takes quads: a triangle is one with its last corner twice, and two triangles in a row that are the halves of a flat face are joined into one (`Face.halfOf`), which halves the vertices of the generated models.
- Textures are bound per model folder (`Obj3D.bindTexture` -> `eln:model/<dir>/<file>`), standalone entity textures, no atlas.

## Items

- Item JSONs are datagen output (`datagen/ElnModels.java` -> `src/generated/resources/assets/eln/items/*.json`). Devices with a 3D draw: `minecraft:select` on `display_context`: `gui` -> flat icon; `ground`/`fixed`/`head` -> `minecraft:special` `eln:device` with `context: "entity"`; everything else -> `context: "hand"`.
- Display poses: `src/main/resources/assets/eln/models/item/device_six.json`, `device_transparent.json`, `device_obj.json` (X-ray scanner via `itemDrawParent()`), as the base of per-item `<name>_3d` models.
- `client/render/ElnItemRenderer.java` (`SpecialModelRenderer`, registered as `eln:device`): opens a GlFrame and calls `GenericItemBlockUsingDamageDescriptor.drawItem(entity)` or `GenericItemUsingDamageDescriptor.drawItem(stack, entity)` when `hasItemDraw()`.
- `client/render/LitProperty.java`: condition `eln:lit` (flashlight on/off icon).
- `client/LampBeam.java`: lamp beams (lit flashlights in either hand, the worn headlamp, the front lamp of a bike or quad bike:
  `LampItem.beamLight`) drawn per pixel by a post effect (`post_effect/lamp_beam.json`, `shaders/post/lamp_beam.fsh`),
  for up to 5 players within 64 blocks, off under an Iris shaderpack. It goes first among the active post effects. The
  beam data is a 128x1 float texture (`eln:textures/effect/beamdata.png`); the level's projection with the view bob
  comes from `mixin/client/GameRendererMixin`. The server lights only the holder's own block (`LampItem.light`);
  1.12's trail of light blocks along the beam is gone (Baughn 2026-11-06). Moved from Stasis Delvers, which drew it
  first.
- `client/render/WornCurios.java` (Curios loaded only): `ICurioRenderer`s draw the worn accessories on players (Baughn,
  todo #166). Battery belt: a band 3 px tall round the waist, 1.2 px off the body (over a chestplate), its faces cut from
  the item icon. Headlamp: its item model on the forehead at 1.15x, following the head. In the helmet slot the headlamp
  is leather armour and draws as a leather cap. Curios' per-slot render toggle hides them.
- Optional built-in resource pack `resourcepacks/schematic_icons` (schematic item icons), added in `ElnClient`.

## Burnt devices

- Publish header bit `HEADER_BURNT` (in `SixNodeElement` / `TransparentNodeElement`) -> render field `burnt`.
- BER draws the device, then draws it again with `frame.soot = true`: opaque geometry is re-emitted with `Blend.ASH` using `textures/misc/ash.png` (`ASH_COLOR`, or the element's own texture tinted with `CHAR_COLOR` when cutout-masked); all blended parts are skipped (`if (soot && blend) return;`).
- `SixNodeElementRender.drawBurnt()` returning true replaces both passes (electrical cables draw their own burnt-through look).
- `NodeBlockEntity.burntSmoke()`: occasional smoke particle; the entity skips the render's `refresh` while burnt (no
  animation, no working particles), and `LoopedSoundPlayer` plays no loop of a burnt render.

## Cables

- Six-node cables: `cable/CableRender.java` (`connectionType`, `drawCable`, `drawKnuckles`), `cable/CableRenderDescriptor.java` (sprite, width, height), drawn per frame through the shim by e.g. `sixnode/electricalcable/ElectricalCableRender.java`. `tileEntityNeighborSpawn()` -> `notifyNeighborSpawn()` would refresh the connection look when a neighbour block entity appears, but nothing calls it in the port.
- `cable/CableTerminals.java` (26.x): devices opt in to floor terminal plates; a floor cable connecting there draws a lug.
- Grid lines: `gridnode/GridRender.java` builds `Catenary` lists from the published links.
- Voxel cables: baked, see voxel-cables.md.

## Sounds (client)

- Looped: render objects describe loops (`sound/LoopedSound.kt`, server-safe) and register them with `addLoopedSound`; `sound/LoopedSoundPlayer.java` (client) ranks the audible loops every half second (volume faded over 16 blocks of linear attenuation) and gives the `MAX_PLAYING` (24) loudest a ticking sound instance that follows its volume/pitch; an instance stops after 2 s of silence or when it drops out of the ranking, so idle machines hold no OpenAL source (the pool is ~247 and a full pool silences vanilla too).
- One-shots: server packet `Eln.packetPlaySound` -> `SoundCommand.clientPlayer` = `sound/SoundClient::play` (linear falloff; 1.12 block muffling not ported). Event names: `sound/ElnSounds.java` + `assets/eln/sounds.json`.
- Subtitles (todo #649): every event in `sounds.json` has a `subtitle` (`subtitles.eln.*`, English in `datagen/ElnLang`). A vanilla sound whose own subtitle would say something else (a minecart for a turbine over speed, fire put out for a burn-out, a silverfish for the replicator) is an EA event aliasing it (`"type": "event"`) and played as `ElnSounds.event("eln:...")`, on the server too (the events are registered on both sides). Vanilla ones kept where their subtitle is true: lever clicks (`random.click`, the machine lever), button clicks, buckets, dye on the bike, "Item packed" for kits. Loops caption while they play (the engine refreshes a looping sound's subtitle every 10 ticks while its volume is over 0) and identical text is one line, so layered loops share a key (`rotor_tone`/`rotor_air`; the wind turbines). `SoundSubtitlesTest` checks the subtitles against the generated lang and every sound the code names against `sounds.json`.
- Decision (Baughn): later, synthesize machine sound client-side from device state instead of server packets.

## X-ray scanner, tutorial sign, probes

- X-ray: `client/XRayScan.java` (client) scans the grid every other client tick for the held, switched-on scanner and installs `XRayScannerDescriptor.pictures`; the item draw shows it. Ray marching in `item/xray/XRayRayMarch.java`, ore matching by tags in `item/xray/XRayFilter.java` (invalidated on `TagsUpdatedEvent`), filter screen `client/gui/XRayScannerScreen.java`.
- Battery-charge bars on the HUD (the worn belt's, `client/BeltHud`; the bike's, `client/BikeHud`) are one drawer,
  `client/gui/EaGauge.chargeBar`: rim, dark inside, fill by charge from the left or the bottom, green over half, amber
  over a fifth, red below; each HUD keeps its own place and size.
- Port names (`client/PortHud`, GUI layer `eln:port_label` above the crosshair): what the port the player points at is
  for, just under the crosshair, always on (Baughn 2026-12-13). The server resolves it (`node/voxel/PortAt`, every other
  tick on a new aim, once a second on the same one) and sends `Eln.packetPortLabel` only when it changes ("" clears).
- Tutorial sign HUD: `sixnode/tutorialsign/TutorialSignHud.java`, GUI layer `eln:tutorial_sign` (registered above all): nearest sign within one block shows its text top-left.
- Jade: `compat/jade/ElnJadePlugin.java` (`@WailaPlugin`, compileOnly dep): server data provider on `NodeBlockEntity`, lines from the device's `getWaila`; details while sneaking or with config `probe.details`. TheOneProbe: not ported (no 26.x build).

## Radial menu

- `client/gui/RadialMenu.java` (the chisel's brush menu; see networking-gui.md): drawn in `extractRenderState` with `GuiGraphicsExtractor.fill` only, one 1-pixel row of spans at a time (the extractor has no arbitrary-polygon fill and its render state is private): translucent dark segments (`0x90101010`), the hovered one lighter, the current choice green, 1-pixel gaps between segments and rings, labels with `centeredText`. No background blur (`extractBackground` is empty), not a pause screen.

## Performance (R6, 2026-10-11, OpenGL and Vulkan alike)

- Per device per frame: LV cable ~1.2 us, macerator ~29 us; cost is per-vertex submission (~11 ns/vertex), recording a macerator ~8 us. Heaviest: Gas Turbine ~18.9k vertices, Steam Turbine ~15k (before triangles were joined into quads).
- Typical base: ~1-3 ms/frame. Bad case: hundreds of machines or many big turbines in view.
- Voxel cables/pipes (`VoxelModel`) and the FE exporter are block models. The devices' unchanging parts are drawn by the chunk (next section); what moves, blends or glows stays per frame.

## Static parts in the chunk (Baughn 2026-11-12)

A base of machines cost the client most of its frame in device geometry sent again every frame (about 133,000
vertices a frame at the Stasis Delvers workshop). Now the chunk's own mesh draws whatever part of a device does not
change, and the block entity renderer draws the rest. The draw code is untouched: nothing declares a part static.

- How: the renderer still runs the device's draw every frame. `GlSubmit.openBlock` keeps the camera-relative
  translation out of the matrix stack (`GlFrame.openBlock`), so a part's matrix is the same from frame to frame.
  Each display-list replay is a `Bake.Call` (primitive, matrix, colour, texture, cull/fullBright/lit). A call that
  stayed the same for 0.4 s settles: `ChunkBake` adds it to its section and has the section meshed again
  (`AddSectionGeometryEvent`, `BakeMesh.write`). Once the mesh on screen holds it (`Call.shown`), `Device.skip`
  answers true and the renderer leaves that replay out. A call that changes or is not drawn again leaves the section
  in the same frame and the renderer draws it. A part that changes soon after it settled (within 16 times its wait)
  waits twice as long next time, up to 60 s: blinking parts end up with the renderer.
- Never in the chunk: blended draws, soot and ghost (preview) draws, a burnt device, immediate-mode geometry (not a
  display list), lines, texture coordinates outside 0..1 (a sprite cannot repeat), textures made at run time
  (`eln:dynamic/...`, the data logger's graph), a frame whose pose is more than a translation, and text and item extras.
- Transformer coils are in the chunk (branch `coil-bake`, todo #423): a pattern that depends on the configuration is
  made of geometry and vertex colour over a few greyscale sprites, not painted into a texture at run time. A coil's
  sides are one quad a turn of a layer (64 at most), each the whole "one turn" sprite; its ends use one of ten "N
  rings" sprites; the wire's colour is the call's colour (`WindingTexture.tint`). Three sets of sprites: normal,
  bright wire (a channel over 212) and dark wire (every channel under 70). The files are `assets/eln/sprites/winding/*.png`, written by
  `tools/winding_sprites.py`; `CoilBakeTest` checks them against `WindingTexture` and that a settled coil leaves the
  renderer no vertices.
- Exactly once: a quad is on screen from the renderer or from the chunk, never both or neither. The mesh a section
  shows is found by its compile task's start time: each compile of a section with calls takes a snapshot on the
  render thread, and the mesh on screen holds the last snapshot taken before its task started. A mesh that maps to no
  snapshot counts as holding nothing. `ELN_BAKE_STATS` counts quads a mesh holds and the renderer also drew
  ("stale in meshes": the frames between a part's change and the section's next mesh) and any miscount.
- Section: all of a device's calls go into the section of its block (`Device.home`), however far the model reaches.
  The game draws a block entity only while its own section is drawn, so chunk and renderer show the device under the
  same condition; and a section of nothing but air is never compiled, so a part could not be put where it lies.
  The exception: a transparent-node device with a render box (`renderBounds`: autominer pipe, tanks, heat
  exchangers, grid spans) is kept in `TransparentNodeElementRender.REACHING`; when its section is out of the frustum
  but its box is in it, `TransparentNodeRender.onExtract` (`ExtractLevelRenderStateEvent`) extracts it itself. That
  frame is not attached to the bake, so it draws everything and leaves the bake state alone (the baked copy is in the
  section that is not drawn). A section in view but culled by the occlusion graph is left alone: drawing every such
  device in full behind the rock would cost frames. The game's extractions are told apart by `GlFrame.renderFrame`.
- Hanging lamps (Baughn 2026-11-15, todo #473; `sixnode/lampsocket/LampSwing.java`): **indoors a hanging lamp
  hangs still** and so its chain and head settle into the chunk like any static part; **outdoors** the wind swings it
  every frame in all weather (as 1.12) and the renderer draws chain and head every frame (only the base, which never
  moved, is in the chunk). There is no "bake in clear weather" path, on purpose: it would only help the best case.
  Outdoors = sky light at the lamp's block >= 14 (`LampSwing.OUTDOOR_SKY_LIGHT`: open sky, or beside it, as under
  the arm of a lamp post; a hanging lamp always has its ceiling block above it, so "sees the sky straight up" would
  not do). `LampSocketRender.refresh` reads it every 1 to 1.25 s, not per frame, so a roof built or removed is
  noticed within that. Something moving past (a living thing or an arrow within 2 blocks, looked for every 0.1 s as
  before) still pushes a lamp indoors: it goes back to the renderer in that frame, swings, the swing dies out (about
  50 s from 9 degrees; the damping is 1.12's), and when its amplitude is under 0.1 degrees (`REST_ANGLE`) it is set
  to exactly 0 and settles again. Tests: `LampSwingTest`, GameTest `lamp_rest`.
- Far away: a block entity is drawn within 64 blocks. Past that the settled parts stay in the chunk (Baughn: keep
  them visible), and what moves or glows is not drawn, as before (Baughn 2026-11-13: left out rather than drawn
  standing still; most of it shows only up close). To keep the chunk's copy current without the
  player having been near, the two node renderers' `shouldRender` also answers true beyond 64 blocks when
  `ChunkBake.farDue` says the device is due a **far frame**: the same draw code into a frame flagged far, whose
  display-list replays go through `Device.skip` and which is never submitted. Near or far is decided by the
  range test (to the block's centre, or to the nearest point of a transparent-node device's `renderBounds`) with the camera position the game passes to both `shouldRender` and `extractRenderState`, so
  both agree; it is carried in the render state. Far frames come in runs of samples 0.4 s apart: a run starts on
  the device's first far frame, after a near frame, after a packet (`ClientPacketHandler.forNode` tells
  `ChunkBake.published`) and on a retry 10 to 160 s after the last run. A settled call a sample does not find
  again is held in its section until the run ends, so a part that changes far away is swapped in one re-mesh,
  not removed and added. A part that keeps moving is left out. At most 64 far frames a rendered frame; burnt
  devices get none. The rules and their reasons are in `Bake.Device`'s javadoc; `BakeTest` tests them.
- Draw code at a distance (audited for far frames, 2026-11): no `draw()` sends packets beyond its own range (the
  data logger and the signal processor `watch()` only within 32 and 6 blocks), plays sounds or spawns particles;
  those happen in `refresh`, which runs for every loaded device whatever the distance. What draw code writes (random
  LEDs, the breaker's clock) is harmless when drawn far.
- Light: not part of a call. The snapshot reads each device's packed light as `BlockEntityRenderState` does, and the
  game meshes a section again when light in it changes. The colour carries the entity shader's shading (two lights
  of 0.6 over 0.4 ambient, the normal a signed byte per axis), since the chunk shader has none.
- Textures: `ModelSprites` (a `SpriteSource` named in `assets/minecraft/atlases/blocks.json`) stitches `assets/eln/model` and
  `assets/eln/sprites` (not `sprites/gui`) into the block atlas, padded to multiples of 16 pixels, alpha made 0 or
  255 at the renderers' cutoff. Always, whether or not the chunk draws parts: 211 textures made no difference to
  the atlas' size on the Stasis Delvers pack (4096x2048).
- Switches: client config `rendering.staticPartsInChunks` (`config/eln-client.toml`, default true; `ElnClientConfig`),
  applied at once. `-Deln.bake` or `ELN_BAKE` = `off`, `on` or `force` (leave settled parts out without asking
  whether the mesh shows them) wins over it. If writing a section's parts throws, it is logged once and the baking
  switches itself off; reloading the config turns it on again.
- Measuring: `-Deln.bakeStats=true` or `ELN_BAKE_STATS=1` logs every 600 frames where the vertices went (in-chunk,
  const, moving, blended...), per render class, and why constant ones are still with the renderer (changed, waiting,
  waiting longer, no sprite, mesh not shown yet). At the workshop: 80-86% in the chunk.

### Render benchmark (todo #424)

Two tiers. Only the client tier says anything about fps: on 2026-11-12 a BufferBuilder microbenchmark showed 30 % and
the client's JFR showed nothing. Compare either with `tools/bench/render-bench-compare.py A.json[,A2,A3] B.json[,...]`.

- CPU tier (`gametest/bench/RenderBench.java`, no GPU):
  `./gradlew runGameTestServer -PelnRenderBench=/abs/FILE.json [-PelnBenchLabel=NAME]`. Every device of
  `publish_render`, as placed (empty, unpowered). Per device: `vertices` of one draw, `recordNs` (ns per draw into a
  `GlFrame`, bake off), `packNs` (copying the batches into a buffer in the entity vertex layout: a scale for the
  write loop, not BufferBuilder), then with a host that bakes: `settledCalls`, `settleFrame`, `rendererVertices` and
  `chunkVertices` (who draws what once the mesh is shown), `bakedRecordNs` (ns per draw that is left), `meshNs` and
  `meshVertices` (`BakeMesh.write` of the settled calls: EA's part of a section compile). Times are the median and
  the minimum of 7 batches of 200 draws after 300 warm-up draws. The vertex and call counts are exact and the same
  from run to run; totals of times repeat within about 3 %, single devices within about 2x.
  With `-PelnRenderBenchBase=/abs/EARLIER.json` the run fails when a device's exact fields (`gametest/bench/RenderBenchGate.java`)
  differ from that result, and names the devices: the gate for "this change must not alter what is drawn".
- Client tier (`client/RenderBenchClient.java`, counters in `gl/RenderProbe.java`, sums in `gl/BenchRun.java`):
  launch with `-Deln.renderBench=FILE.json` (or `ELN_RENDER_BENCH`; relative to the game directory), or type
  `/elnbench` in a world. Options `-Deln.renderBench.views="name=x,y,z,yaw,pitch[,spinDegPerSecond];name=here"`
  (default: where the player stands; a view with coordinates is reached with `/tp`, which needs the permission),
  `.settle=40`, `.measure=30` (seconds), `.label=NAME`, `.quit=true`. Per view: frames, fps, frame ms and EA ms
  (mean, p50, p95, p99, max), EA's share, per-frame means of the probe counters (`recordNs` device draw code and
  GlFrame, `farNs` far frames, `submitNs`, `writeNs` and `writeVertices` the vertex write loop, `refreshNs`,
  `snapshotNs`, `devices`, `batches`), per second `meshNs`/`meshVertices`/`meshSections` (chunk compile, worker
  threads), `settles`/`drops`, and the bake's state. The file also says GPU, window, render distance, fps limit,
  vsync and `capped`: run uncapped with vsync off, or frame times only show the cap.
- The probe is off unless a benchmark runs (one static boolean per hook).

| Class | Role |
|---|---|
| `gl/Bake.java` | calls, devices, settling; no client classes |
| `gl/BakeMesh.java` | a call's quads as chunk vertices, shaded |
| `gl/BakeStats.java` | the measurement |
| `client/render/bake/ChunkBake.java` | sections, snapshots, which mesh is on screen, the switch |
| `client/render/bake/ModelSprites.java` | the textures in the block atlas |

## Tests

- GameTest `gametest/PublishRenderCase.java`: every device with a render: server publish packet read by a fresh client BE, consumed exactly, draw does not throw and emits vertices.
- `gametest/BakeOnceCheck.java` (run by `publish_render` for every device, and by `autominer_spin` with a part that starts to move): the device drawn with its parts in the chunk shows every quad exactly once, in the same place and colour, also after only far frames; see testing.md. `src/test/java/mods/eln/gl/BakeTest.java`: settling, waits, the section, the override, far frames.
- `src/test/java/mods/eln/sixnode/lampsocket/LampSwingTest.java` and GameTest `lamp_rest` (`gametest/LampRestCase.java`): a hanging lamp indoors leaves 0 vertices with the renderer, outdoors it moves every frame and stays there; see "Hanging lamps" above.
- `gametest/ItemDrawCase.java`: every 3D item draw records vertices without exceptions. `gametest/XRayCase.java`: X-ray filter, state machine, menu, item draw. `src/test/java/mods/eln/item/xray/XRayRayMarchTest.java`.
- `src/test/java/mods/eln/gl/FrameStatsTest.java`, `BenchRunTest.java`: the render benchmark's percentiles, view parsing and per-frame sums. The benchmark itself: "Render benchmark" above.
- `/elnlab gallery|burn|cables` (`gametest/LabCommands.java`): visual comparison scenes and stress scenes for frame times.

## Gotchas

- Every GL11 call outside an open frame is silently discarded; draw code must run inside a BER/item `submit`.
- `GlFrame` is single-threaded and shared; drawing an EA item inside a device draw reopens it (hence GlSubmit's extras copy).
- A render's `networkUnserialize` must read exactly what the element wrote; a short read garbles the following six-node faces (guarded by `PublishRenderCase`).
- Opaque draws in different states (`Key`s) have no order among themselves: each key is a render type, and the game
  draws a phase's render types in the order of a hash map over them, which differs from launch to launch. Draw code
  that puts two opaque things in the same place and counts on the second covering the first (1.12's lit suspended
  lamp: its head shaded, then again at full light) shows either one. Draw the one that should be seen
  (`SuspendedLampDrawTest`). Blended draws come after the opaque ones, so glow and halo overlays are safe.
- Stale comments: `GL11` javadoc says lines are dropped (they are recorded as LINES batches now); element render javadocs still say looped sounds are "not here yet".

## Battery charger (Baughn 2026-10-28)

- LEDs: green and steady when a battery is charged; red and blinking (1 Hz, 0.5 s on, 0.5 s off) while it charges, so
  the two read apart without colour; all off without power (switched off, or under a tenth of the rated voltage at
  the input: `BatteryChargerElement.powered`, published when it changes; the render reads `powerOn` and the voltage).
- The batteries lie flat in their cubicles (3/16 square, a pixel deep), 0.18 across and four times an item frame's
  thickness, instead of small spinning items. On a ceiling the body (cubicles, LEDs, batteries) is turned half round, so it reads as on a floor
  or wall from where it was placed: battery tops away from the viewer, slots in the same order.
- The cubicles are grey: their faces map to the top-left 5 x 5 px of `model/batterychargera/batterychargera.png`,
  painted by `tools/textures/charger_cubicles.py`.
- A model texture's unused texels are best filled with the nearest used texel's colour, not a loud one: a pixel right on a
  face's edge can sample the texel outside it (magenta along the Standard Alarm's edges, dark on the Fire Buzzer's,
  2026-12-30). `tools/textures/pad_unused.py FILL TEXTURE.png MODEL.obj...` does that for the texels of one fill colour.

## Hot things glow: Incandescence (Baughn 2026-10-28)

`misc/Incandescence` is the one rule for every device that heats up on the outside: the Large Rheostat (its `coil`
part), the electric heater (its coils, a separate model part `element` since `mods.eln.cad.models.ElectricHeater` splits
them out), the power resistor (its core), six-node thermal cables and voxel thermal cables ("not truly realistic for
the insulated thermal cables, but ... for charm"). The rheostat's drum is its own model part (`coil`, split out of
`main`: faces with every corner within 0.30 of the axis) so its fins stay dark: glowing the whole `main` lit every fin face like a pane of coloured glass
(AdventurAgent).

- **Look:** nothing below the Draper point (525 C); colour from a smith's heat scale (dull red, blood red, cherry,
  orange-red, orange, yellow-orange, yellow, white at 1300 C); brightness = sqrt of the black-body radiance above
  525 C, 1 at 1100 C, up to 1.3. The power resistor burns out at 130 C, so it glows on its own warning scale
  (`warningCelsius`: dark below 60% of its limit, 900 C's orange at the limit).
- **Self-lit:** `drawGlow(celsius, part)` draws the part again over its normally lit self, full-bright and additive in
  the heat colour; very hot parts get a second additive pass toward yellow-white. The 1.12 rheostat only tinted the
  mesh by black-body colour (never brighter than the texture), from 281 C on; it now follows the physical scale.
- **Halo:** `drawHalo(celsius, size)` is a camera-facing additive disc (`GL11.faceCamera`, the camera's rotation from
  `UtilsClient.Hooks.cameraRotation`; as vanilla's conduit eye, the BER pose has no view rotation), bright in the
  middle and black (adding nothing) at its rim: fake bloom. Daylight on the block (`Hooks.skyLight`) fades it to 15%
  (Baughn: subtle by day).
- **Voxel cables** are in the chunk mesh, so their glow is an overlay: the node publishes one glow step byte per part
  after the parts' bytes (`VoxelNode.publishBeforeElements`, 25 K steps, outside the part hash: a glow change doesn't
  re-mesh the chunk); `SixNodeRender` draws the outer surface of the block's hot cable boxes (`cableSurface`: no faces at the
  joints with the next block or between a run's own pieces, coincident faces once, merged into rectangles; drawing
  whole boxes doubled up there, a bright line at every joint), additive and untextured, 0.1 px proud, and one small
  halo per block; it renders a voxel block with glowing cables even without elements. A cable drawn from its shape
  (docs/voxel-cables.md, "Cable shape") glows along it instead: the faces of its sweep and corner boxes, 0.1 voxel out
  along their normals (`VoxelGeometry.shapeGlow`); its caps where it meets the next piece lie inside the cable, which
  hides them (a capped free end glows, as it should). Faces are not merged, so where a corner box shares a plane with
  the sweep the two add up. Both kinds reach `Incandescence.drawCableGlow` as glow polygons (`stripPolygons` for the boxes').
- **Block light (server):** the device's own node block emits it (`Node.setLightValue`, as a lamp on its own block):
  `lightLevel` 1 at 525 C, 2 dull red (575), 8 orange (900), 14 at 1250, 15 at 1350. `Incandescence.Light` checks
  every 10 ticks, goes up at once and down only 25 K below the step (`HYSTERESIS`), takes each change from a per-level,
  per-tick budget of 16 (`BUDGET_PER_TICK`) so a long hot cable run can't flood the light engine, and always reports
  its first check so a node's saved light can't outlive a cooled device. A voxel block lights to its hottest thermal
  cable (`VoxelNode.recalculateLightValue`). Devices publish their temperature when the glow's 25 K step changes.
- Tests: `IncandescenceTest` (levels, hysteresis, the first check, look, steps, the warning scale) and the GameTests
  `hot_things_light_their_block` and `electric_heater_heats_a_thermal_cable` (the heater's back face feeds a floor
  thermal cable, six-node and voxel). In a lab, `/elnlab heat <pos> <celsius>` holds a node's thermal loads at a
  temperature (above a device's limit it burns, as it would).

Animations (turning parts, levers, blinking, particles, glow, levels, items in machines): see [animation.md](animation.md).
