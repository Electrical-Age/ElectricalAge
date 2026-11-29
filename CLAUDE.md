# Electrical Age, Minecraft 1.21.1 backport (of the 26.x port)

Electrical Age (mod id `eln`) simulates electrical, thermal and mechanical networks in Minecraft. It uses a
circuit (MNA) solver, a thermal network and a fluid sim. This tree is the upstream 26.x port (branch `ports/26.3`,
commit 6fc512d) backported to **Minecraft 1.21.1 on NeoForge 21.1.259**, with **Java 21** and Kotlin.
`docs/backport-1.21.1.md` lists how the 26.x APIs map onto 1.21.1 (compat shims, rewritten subsystems); the other
`docs/` pages describe the 26.x design, which the backport keeps. `README.md` and `CONTRIBUTING.md` describe older
versions.

## Build and test

JDK: 21 (Mojang ships 21 with 1.21.1). `build121.sh [tasks]` runs Gradle with `JAVA_HOME`/`JDK21` set to
`$JDK21`, or else to `~/.jdks/jdk-21*` when present. Without either, Gradle looks for a JDK 21 itself (JAVA_HOME,
installed JDKs) and downloads one through the foojay resolver if none is found.

| Task | Command |
|---|---|
| Build the jar (`build/libs/eln-1.21.1-0.1.0-port.jar`) | `./build121.sh build` |
| Unit and property tests (JUnit 5 + vintage, jqwik) | `./gradlew test` |
| All GameTests headless (exit code = number of failed tests) | `./gradlew runGameTestServer` |
| Cable benchmark instead of the tests | `./gradlew runGameTestServer -PelnBench=result.json [-PelnBenchLabel=name]` |
| Datagen: lang, tags, recipes, item models into `src/generated/resources` | `./gradlew runData` |
| Dev client / server | `./gradlew runClient` / `./gradlew runServer` |

- `src/generated/resources` is committed. Rerun `runData` after you change items, models, recipes or lang,
  and commit the output with the change.
- `build121.sh` only sets the JDK variables. The build needs nothing else.
- Before you push, `build`, `test` and `runGameTestServer` should all pass. The golden comparisons
  (`golden/1.12/*.json`) are GameTests. Every difference from them must be explained (see `docs/testing.md`).

## Commits and branches

- Work on `ports/1.21.1` (or a topic branch off it); its history starts from upstream `ports/26.3` at 6fc512d.
  Push to `origin` (the backport's own repository). `upstream` is github.com/Electrical-Age/ElectricalAge: fetch
  `ports/26.3` from it to merge later 26.x changes, and never push to it.
- `.github/workflows/build.yml` runs `build` and `runGameTestServer` on every push and pull request; a `v*` tag
  also attaches the jar to a GitHub release.
- One logical change per commit. Messages are plain English: a short subject that says what changed for the
  player or the code (e.g. "Keep nodes this version cannot load instead of deleting them"), then a body that
  says why and notes any save-format or gameplay impact. Note Baughn's decisions where they drove the change.
- Never change saved NBT keys, `eln-ids.json` ids or registry names without an upgrade path
  (see `docs/persistence.md`).

## Coding conventions (as observed)

- Java and Kotlin are mixed, both under `src/main/java/mods/eln/`. The 1.12 heritage (sim, most devices) is Java.
  Kotlin covers mechanical devices, some chips and items, and `node/published.kt`. Keep new code in the language
  of the code around it, and don't group classes by language.
- 4-space indent, LF line endings, UTF-8 (`.editorconfig`). Mojang (official) names throughout.
- Comments are terse javadoc sentences that state what the code does and why, for example
  `/** readFromNBT(nbt, "") on every INBTTReady entry of the lists, in order; other entries are skipped. */`.
  Gameplay decisions are attributed in comments ("Baughn: ..."). Don't cite files outside the repo, and don't
  leave phase markers ("comes with P3").
- Behaviour that the 1.12 version got wrong is fixed rather than ported. Record the fix in a test and in
  `docs/porting-notes.md`.
- Every device change gets a GameTest under `src/main/java/mods/eln/gametest/cases`. The harness also runs a
  save/load round trip on every node a test builds.

## Specification (docs/)

- [docs/architecture.md](docs/architecture.md): entry points, package map, node kinds (six-node, transparent, voxel, grid, ghosts), descriptor/element/render, registries, lifecycle.
- [docs/simulation.md](docs/simulation.md): simulator tick order, element process lists, MNA solver, thermal network, failures, stability invariants and the tests that guard them.
- [docs/voxel-cables.md](docs/voxel-cables.md): voxel cables and pipes (VoxelNode, CableNet, routers, kits), the CableConverter six-node -> voxel upgrade, the benchmark.
- [docs/persistence.md](docs/persistence.md): ElnWorldSaves node files, NodeManager tags, save-tag upgrades, kept orphans, NBT keys, eln-ids.json, ghosts.
- [docs/networking-gui.md](docs/networking-gui.md): ElnNet payloads, publish/sync, GUI packets, menus and MenuSpecs, screens and JSON layouts.
- [docs/rendering.md](docs/rendering.md): the GL11 facade -> GlFrame -> GlSubmit pipeline, BERs, OBJ models, item rendering, sounds, HUDs.
- [docs/capabilities.md](docs/capabilities.md): energy, fluid and item capabilities, sides, burnt and client rules, invalidation.
- [docs/content.md](docs/content.md): items, ores and worldgen, oil, recipes and machine recipe lists, datagen, tags, config, tools/ and script/.
- [docs/testing.md](docs/testing.md): unit/property tests, the GameTest harness, golden data, the cable benchmark, how to add a test.
- [docs/cad.md](docs/cad.md): the checked model library (cad/): solids, emitters, the checker, textures, previews.
- [docs/porting-notes.md](docs/porting-notes.md): 26.x decisions, differences from 1.12, gameplay changes, deferred work.
