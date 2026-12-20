# Minecraft Mod - Codename : ELN

[![Build Status](https://travis-ci.org/Electrical-Age/ElectricalAge.svg?branch=develop)](https://travis-ci.org/Electrical-Age/ElectricalAge)
[![FOSSA Status](https://app.fossa.io/api/projects/git%2Bgithub.com%2FElectrical-Age%2FElectricalAge.svg?type=shield)](https://app.fossa.io/projects/git%2Bgithub.com%2FElectrical-Age%2FElectricalAge?ref=badge_shield)
[![Codacy Badge](https://api.codacy.com/project/badge/Grade/0dd12c97357f4542903a667fa82a852c)](https://www.codacy.com/app/Baughn/ElectricalAge?utm_source=github.com&amp;utm_medium=referral&amp;utm_content=Electrical-Age/ElectricalAge&amp;utm_campaign=Badge_Grade)

> ## Minecraft 26.3 port — alpha
>
> This branch ports Electrical Age (upstream branch `ports/1.12`) to **Minecraft 26.3 / NeoForge `26.3.0.119`** (Java 25 + Kotlin).
> It was done in October 2026 by an AI agent (Claude, as "tsugumi-lab") for the Erisia server, at Baughn's request. It's currently undergoing playtesting on said server.
>
> - **Requirements:** Minecraft 26.3 and NeoForge `26.3.0.119` (pinned in `gradle.properties`). Optional integrations (Jade, JEI, Curios, GuideME, trainmod, Inventory Profiles Next) are detected at runtime.
> - **Status:** Potentially playable; playtesting is in progress. Unit and property tests live in `src/test` (`./gradlew test`), headless GameTests run via `./gradlew runGameTestServer`, and ops have `/eln describe` for inspecting nodes and entities.
>   Only light human play-testing so far: expect bugs.
> - **Deliberate behaviour changes** (bugs fixed against real physics rather than ported): generator heat retuned and
>   its thermal watchdog enabled, motor efficiency 0.9, fuses trip at 1.08x and breakers at 1.05x, transformer/capacitor
>   currents reported correctly, generators motor with the same droop law they generate with (uncapped: a stalled
>   motor on a stiff supply will overheat; build inrush protection). Many more. See `docs/porting-notes.md`.
> - **Known gaps:** the legacy wiki link below describes the 1.7.10 version, and is unlikely to be very helpful. For this port, see `CLAUDE.md` and `docs/`.
> - **Building:** JDK 25 (`JDK25`, Gradle and mod) and JDK 21 (`JDK21`, NeoForge data/GameTest runs), then `./gradlew build`. See `CLAUDE.md` and `build.gradle`.

Electrical Age (ELN) is a Minecraft Mod offering the ability to perform large-scale in-game electrical simulations.

Look at the official project website [electrical-age.net](https://electrical-age.net/) and [the Wiki](http://wiki.electrical-age.net/) to get general information. [This official Minecraft forum post](http://www.minecraftforum.net/topic/2741783-172forge-electrical-age-mod-beta-146/) is updated on major releases. There is also a [Discord server](https://discord.gg/YjK2JAD).

## How to get started

**ElectricalAge is Minecraft 26.3 compatible only. NeoForge `26.3.0.119` (pinned in `gradle.properties`) is needed.**

1. Install NeoForge for Minecraft 26.3.
2. Copy the built mod jar (`build/libs/eln-26.3-0.1.0-port.jar`) into `.minecraft/mods/`.
3. Launch Minecraft with your NeoForge 26.3 profile.

### Building from source

From a checkout of this branch, build and test with Gradle (Java 25 for Gradle and the mod; Java 21 is also read by `gradle.properties` for NeoForge data and GameTest runs):

```sh
$ ./gradlew build
$ ./gradlew test
$ ./gradlew runGameTestServer
$ ./gradlew runClient
```

Other common tasks: `./gradlew runServer` (dev server), `./gradlew runClientData` (regenerate `src/generated/resources`).
With Nix, `direnv allow` (or `nix develop`) gives a shell with both JDKs Gradle needs, the client's native
libraries, and Python for the icon tools in `tools/icons`. Without Nix, set `JDK21` and `JDK25` to JDK homes
(see `gradle.properties`). For full developer documentation, see [CLAUDE.md](./CLAUDE.md) and `docs/`.

## Contributing

We appreciate any help from the community to improve the mod. You can find more information [here](./CONTRIBUTING.md).

## ABOUT

Here is some highlighted features:

A better simulation
> Electrical simulation with resistive and capacitive effects. Behaviour similar to those of real life objects.

Multiple electrical machines and components
> Furnaces, Solar panels, Wind turbines, Batteries, Capacitors, ...

Break the cube
> Cables, sensors, actuators, alarms, etc. can be placed on each face (outer and inner) of a cube, which allows a significant reduction of the consumed space by electrical installations.

Night-lighting revisited
> Lamps, switches, captors, ...

Small and big electrical consumers
> From lamps and electrical furnaces to miners and transporters...

Incredible tools
> XRay scanner, flashlight, portable mining drill...

Interoperability
> Old redstone circuits can be exploited with electrical <-> redstone converters.

Game lifetime/complexity extended
> A consequent list of new raw materials and items...

## CURRENT STATE

Electrical Age is still in **Beta**.
Use at your own risk and do map backup frequently.

## MAIN DEVELOPERS

- **Dolu1990** (Historical code guru, concepts, some 3D models)
- **Svein Ove Aas, aka. Baughn** (Code, some 3D models, concepts, porting, network security checks)
- **jrddunbr** (Code, concepts, some 3D models, more)
- **cm0x4D** (Sound engineer, code and 3D models/texturing, concepts)
- **lambdaShade** (3D models/texturing/graphics maestro, concepts, some sounds and lines of code)
- **metc** (Website/Wiki webmaster)

## MAIN CONTRIBUTORS

Code/models:

- **bloxgate** (some tweaks)
- **DrummerMC** (bug fix)
- **ltouroumov** (bug fix)
- **meelock** (typo fix)
- **Sukasa** (code enhancement)
- **DrummingFish** (GUI text parsing, cleaning/refactoring, some tweaks)

Languages:

- **bomdia** (it_IT)
- **KLsz, aneBlack and Ahtsm** (zh_CN)
- **dcbrwn** (ru_RU)
- **XxCoolGamesxX** (es_ES - deprecated)

Mod promotion:

- **TheBroBeans** (initial promotor)
- **don_bruce/BenPlotz** (forum expert, [video tutorials](https://www.youtube.com/channel/UCRYhOQhspQqIBvL8kiDu2Rw))
- ...

The full list of contributors is [available here](https://github.com/Electrical-Age/ElectricalAge/graphs/contributors).

## LICENSE

The source code of this mod is licensed under the LGPL V3.0 licence. See http://www.gnu.org/copyleft/lesser.html for more information.

Most graphics and all 3D models are licensed under the Creative Commons Attribution-NonCommercial-ShareAlike 3.0 Unported License. To view a copy of this license, visit http://creativecommons.org/licenses/by-nc-sa/3.0/. These should all be attributed to the Electrical Age team, with the following exceptions:

- src/main/resources/assets/eln/textures/item/2x3_solar_panel.png
  Designed by [Luis Prado](https://thenounproject.com/Luis/).
- src/main/resources/assets/eln/textures/item/scanner.png
  Designed by [Creative Stall](https://thenounproject.com/creativestall/).
- src/main/resources/assets/eln/textures/item/thermal_insulation.png
  Designed by Guillermo Guso from the Noun Project

Some graphics are public domain. These are:

- src/main/resources/assets/eln/textures/item/small_solar_panel.png
- src/main/resources/assets/eln/textures/item/small_rotating_solar_panel.png
- src/main/resources/assets/eln/textures/item/2x3_rotating_solar_panel.png

![logo](https://raw.githubusercontent.com/Electrical-Age/electrical-age.github.io/master/assets/favicon.ico)


[![FOSSA Status](https://app.fossa.io/api/projects/git%2Bgithub.com%2FElectrical-Age%2FElectricalAge.svg?type=large)](https://app.fossa.io/projects/git%2Bgithub.com%2FElectrical-Age%2FElectricalAge?ref=badge_large)
