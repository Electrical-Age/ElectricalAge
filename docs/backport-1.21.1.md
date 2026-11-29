# Backport to Minecraft 1.21.1 (NeoForge 21.1)

This tree is the upstream 26.x port (`ports/26.3`, commit 6fc512d, 2026-11-04) backported to Minecraft 1.21.1,
NeoForge 21.1.259, Java 21. Gameplay, simulation, saves and the device code are the 26.x ones; what changed is the
layer that talks to Minecraft. The other pages in `docs/` describe the 26.x design and still apply, except where
this page says otherwise.

## Build

| Item | 1.21.1 | Where |
|---|---|---|
| Loader | NeoForge `21.1.259`, range `[21.1.259,21.2)`; `modLoader="javafml"` in the mods.toml (21.1 requires it) | `gradle.properties`, `src/main/templates/META-INF/neoforge.mods.toml` |
| Java | 21 toolchain (Kotlin `jvmToolchain(21)`); `build121.sh` points Gradle at a JDK 21 | `build.gradle`, `build121.sh` |
| Optional mods | Jade 15.10.6, JEI 19.69, Curios 9.5.1, GuideME 21.1.22 (compile-only) | `gradle.properties` |
| Datagen | `runData` (the 21.1 single data run), not `runClientData` | `build.gradle` |
| JSpecify | compile-only (21.1 does not ship it; the 26.x code annotates with it) | `build.gradle` |

## Compat layer: 26.x calls on 1.21.1 classes

The 26.x source keeps its shape where a shim can carry it, so later upstream changes merge more easily.

- **Interface injection** (`interfaces.json`, MDG `interfaceInjectionData`) adds interfaces with default methods to
  1.21.1 classes at compile time; mixins in `mods.eln.compat.mixin` (`eln.compat.mixins.json`) add them at run time.
  - `CompoundTag`: `getIntOr`/`getDoubleOr`/... (default when absent or another type), `getCompoundOrEmpty`,
    `getListOrEmpty`, `keySet`. 26.x getters that return `Optional` keep their 1.21.1 names returning plain values,
    so call sites use `getIntArrayOpt`, `getCompoundOpt`, `getStringOpt`... (`compat/nbt/ElnCompoundTag`).
  - `ChunkPos`: `x()`, `z()`.
- **Transfer API** (`mods.eln.transfer`): EA's own implementation of the NeoForge 26.x transfer API it uses
  (`Transaction`, `SnapshotJournal`, `ResourceHandler`, `FluidResource`, `ItemResource`, `FluidStacksResourceHandler`,
  `EnergyHandler`, `SimpleEnergyHandler`, `ItemAccess`, `VanillaContainerWrapper`, `WorldlyContainerWrapper`).
  `mods.eln.transfer.Capabilities` holds EA capabilities with the 26.x names (`Fluid/Energy/Item.BLOCK/ITEM`).
  `transfer/bridge/CapabilityBridge` joins them with 21.1's: EA blocks and items offer `IFluidHandler`,
  `IItemHandler`, `IEnergyStorage`; every other block and item answers EA's capabilities from those (simulated
  first, executed when the outermost EA transaction commits).
- **Saved data**: `compat/SavedDataType` + `compat/CodecSavedData` stand in for 26.x's `SavedDataType` (codec-written
  data; files `data/eln_<path>.dat`).
- **Recipes**: `compat/ElnCustomRecipe` (26.x `assemble(input)`, recipe-book example from `bookIngredients` /
  `bookResult` instead of 26.x `placementInfo`/`display`), `compat/SimpleRecipeSerializer`.
- **Registers**: `registry/ElnDeferred` adds 26.x's `UnaryOperator<Properties>` overloads to the block and item
  registers; block entity types use `BlockEntityType.Builder`; the E-Coal armour has a registered `ArmorMaterial`
  (textures `textures/models/armor/ecoal_layer_{1,2}.png`); the headlamp is an `ArmorItem` (leather).
- **Config**: 21.1 has no SYNCED config type; `ElnConfig` is COMMON, still in `config/eln-synced.toml` (not synced
  to clients).
- **Input**: `client/input/{KeyEvent,MouseButtonEvent,CharacterEvent}` rebuild 26.x's input events from 1.21.1's
  handler arguments, so the screens' handler bodies stay as they were.

## Rewritten for 1.21.1

| Subsystem | 26.x | 1.21.1 |
|---|---|---|
| Device rendering | GlFrame -> `submitCustomGeometry` with EA render pipelines | GlFrame -> `MultiBufferSource` (`client/render/GlSubmit`); `ElnPipelines` builds `RenderType`s on vanilla's entity shaders (cutout / translucent / additive / multiply). GL_LIGHTING off (unlit) has no shader define: unlit vertices get an up normal, which the two level lights shade fully |
| Block entity renderers | extract/submit with render states | `render(be, partialTick, poseStack, buffers, light, overlay)` (`SixNodeRender`, `TransparentNodeRender`) |
| 3D item draw | special model renderer `eln:device` | `ElnItemRenderer` (a BEWLR, registered per item in `ElnItemExtensions`); item models are `neoforge:separate_transforms`: `<name>_icon` (flat) in the GUI, `<name>_3d` (`builtin/entity`, display poses from `device_*`) elsewhere |
| Item model files | `assets/eln/items/*.json` (1.21.4 definitions) | `models/item/*.json` only; flashlights' "on" icon by the item property `eln:lit` (`LitProperty`) |
| Voxel blocks | custom block-state model `eln:voxel_node` | geometry loader `eln:voxel_node` (`models/block/voxel_node.json`) + dynamic baked model (`VoxelModel`) |
| Outlines | `ExtractBlockOutlineRenderStateEvent` | `RenderHighlightEvent.Block` (`OutlineDraw`) |
| Fluids' look | `RegisterFluidModelsEvent` | client fluid type extensions (`ElnClient.fluidLook`) |
| Entities | render states | `MobRenderer<ReplicatorEntity, ReplicatorModel>`, `EntityRenderer<ElectricBike>`; the bike interpolates with `lerpTo` |
| Rider pose | render-state modifier | `HumanoidModelMixin` on `setupAnim(LivingEntity, ...)` reads the vehicle directly |
| Curios renders | 26.x `ICurioRenderer` | Curios 9 `ICurioRenderer` + `CuriosRendererRegistry` |
| Screens | `GuiGraphicsExtractor`, `extract*` | `GuiGraphics`, `render`/`renderBg`/`renderLabels`/`renderWidget` |
| GameTests | registry test functions | `@GameTestGenerator` in `ElnGameTests` (one `TestFunction` per case, structure `eln:floor_WxHxD`) |
| Datagen | per-side events, 26.x providers | `GatherDataEvent`; `RecipeProvider(PackOutput, lookup)`; `TagsProvider<Item>`; `ElnModels` writes the 1.21.1 model layout |

## Data format changes (resources)

- Recipes: ingredients as `{"item": ...}` / `{"tag": ...}` objects (1.21.2+ allows strings).
- Advancements: `minecraft:recipe_unlocked` takes `"recipe"`.
- Loot tables: `conditions` / `functions` lists typed by `condition` / `function`; silk touch as `match_tool`.
- Worldgen: configured features live in `worldgen/configured_feature`.
- Atlases: no item atlas in 1.21.1; the `items/` texture directory joins the block atlas.
- The charcoal nugget's burn time is a NeoForge furnace-fuel data map (`data/neoforge/data_maps/item/furnace_fuels.json`).
- The built-in schematic icon pack (`resourcepacks/schematic_icons/pack.mcmeta`) declares `pack_format` 34; 1.21.1
  can't read 26.x's `min_format`/`max_format`, and a pack it can't read stops the client at start-up.
- `assets/eln/equipment` (26.x armour layers) is unused on 1.21.1, which reads `textures/models/armor` instead.

`src/generated/resources` was converted by script; `runData` regenerates it in the same format.

## Gameplay differences from the 26.x port

- No egg variants or chicken variants in 1.21.1: the egg incubator takes eggs, turtle and sniffer eggs.
- The 26.x server-side middle-click pick is client-side in 1.21.1; picking EA devices works where the client knows
  the block entity's node (single player), otherwise it picks nothing.
- `Item.inventoryTick` runs on both sides in 1.21.1; EA's item updates still run on the server only.

## GameTests on 1.21.1

- `GameTestContext.at` adds 1 to y: 1.21.1's `absolutePos` counts from the structure block, one below the structure.
- The 1.21.1 test world sits below y 0; coordinates in cases are compared with `Math.floorMod` where it matters.
- Client-only classes must not load on the dedicated server (1.21.1 checks it): renders guard `LogTexture` with
  `FMLEnvironment.dist`.
- Bundles have no item handler on 1.21.1 (they are experimental there): the bike trunk's bundle panel check is skipped.
- `-PelnSmoke=WORLD` on `runClient` quick-plays `run/saves/WORLD`, lays `/elnlab gallery` and writes screenshots
  to `run/screenshots/eln_smoke_*.png` (`client/SmokeTest`; nothing happens without the property).

## Known gaps

- The test structures' padding between GameTests (26.x: 8 blocks) is vanilla's spacing on 1.21.1.
- `BuildInfoTest` is skipped outside a git checkout (the build bakes in `git describe`, "unknown" otherwise).
