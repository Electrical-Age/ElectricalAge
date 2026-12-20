# EA energy converter models: synchronous condenser (hand-off)

> Ported to Java (board #44): the model is a class in src/cadmodels/java/mods/eln/cad/models, generated at build time
> (docs/cad.md); the Python script, its commands and its own atlas are gone (the shared palette replaces the atlas).


What: new 3D models for eln:energy_converter_eln_to_other_{lvu,mvu,hvu}block (48 V / 230 V / 400 V), replacing the stub cube.
Design: a small synchronous condenser on a skid. The ribbed stator runs from the EA side (front) to the export side (back).
A terminal box sits on top with tier bushings: 48 V has 2 short ones with green collars, 230 V 3 with one shed and blue,
400 V 3 tall ones with two sheds and orange. The tier paint band matches the cable colours. EA face: terminal plate flush with the face,
down to the floor, with copper studs and a tier stripe. Export face: framed red panel with brass bolts and a copper shaft coupling.

## How it's made (code-CAD)
- `Mc`: a tiny modelling library (box, n-gon prism/frustum, tube) that writes OBJ + MTL with UVs at vanilla
  density (16 px per block, planar per face, shifted into 0..1) and one material group per texture.
  `assets/eln/models/block/energy_converter_<tier>.{obj,mtl,json}` and 9 procedural 16x16 textures in
  `assets/eln/textures/blocks/converter/` (steel, darksteel, copper, brass, porcelain, paint_{green,blue,orange}, export).
- ~930 / 1074 / 1158 triangles (lvu/mvu/hvu), static baked models via `"loader": "neoforge:obj"` (flip_v true,
  corner origin 0..1, verified with a marker texture). No block-entity renderer needed.

## Integration in EA (done)
- Registered in `Wp11Content.registerEnergyConverter()` (`EnergyConverterElnToOtherDescriptor`, 48 V / 230 V / 400 V).
- Assets: generated at build time by `generateCadModels` (`Converter`) into `build/generated/cad`.
- Datagen (`ElnModels.java`): emits per-tier `front=N` blockstate variants pointing at `eln:block/energy_converter_<tier>` and item models inheriting `eln:block/energy_converter_<tier>`.
- Block properties (`EnergyConverterElnToOtherDescriptor`): `.noOcclusion()`, so neighbours keep their touching faces.
