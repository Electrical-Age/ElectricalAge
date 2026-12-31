# Bug reports (`mods.eln.bugreport`)

`/eln bugreport [what went wrong]` (anyone) gathers the machines within 16 blocks of the block looked at, saves a zip in
`eln-bugreports/`, and offers to upload it. Nothing is sent before the player presses Send. Config `bugreport.upload`
(off: only saved) and `bugreport.url` (https only; http to this machine for tests).

| Class | Does |
|---|---|
| `BugReports` | the command, chat texts, the hand-over from the server thread to a thread of its own |
| `Collector` | gathers on the server thread, about 5 ms a tick; a part that throws is noted in `report.json` |
| `Privacy` | what may be in a report (below) |
| `ErrorLog` | EA's latest warnings and errors, kept in memory |
| `ReportZip` | the zip, cut to size; the folder's limits (20 reports, 64 MB); `read` opens a stranger's zip safely |
| `Upload` | one POST to the service (bugcatcher, format v1), answered with the report's ID |
| `Limits` | per player: a report every 2 min, an upload every 10 min, 2 an hour, 5 a day; per server: 5 uploads an hour, 15 a day, failed ones included |

Another mod can send EA's part along with its own report (Stasis's F7): `BugReports.wouldSend` says where it would go
(null: nothing of EA's nearby, or uploads are off), `BugReports.sendWith` gathers and uploads it under the same limits, without
a word in chat. The other mod asks its player first. Both reports hold the same code (`with` in `report.json`).

## What is in the zip

| File | Holds |
|---|---|
| `report.json` | the player's words, versions, mods, config, `-Deln.*` flags, tick times, place, `notes` (what failed or was left out) |
| `nodes.nbt` | the devices' saved data, as in the world save, cleaned |
| `devices.json` | `Describe`'s reports of the devices and EA's entities; each block and its neighbours |
| `fluid/<n>.txt`, `.map.txt` | each fluid network there, whole, as a `NetworkDump` (replay: `ReplayTest`), and which device each node is |
| `fluid/spikes.txt` | the solver's recorded failed and slow steps within 32 blocks in the last hour, newest first |
| `fluid/stats.txt` | `FluidWorld.stats` of those networks |
| `electrical.json`, `.txt`, `.falstad.txt` | `NetDump` of the circuits there, each whole |
| `thermal.txt` | thermal loads and links |
| `errors.txt` | `ErrorLog` |
| `cut.txt` | what was dropped to keep the zip under 7.5 MB (`ReportZip.CUT_ORDER`) |

The recorded steps come from `SpikeRing`, a memory-only ring beside `SpikeCapture`'s files: 8 MB of text
(`-Deln.fluidRingMb`, 0 = off). A restart forgets it.

## Privacy

Saved text is private unless known otherwise: `Privacy` replaces every string by a code keyed with a secret that is
thrown away, except under the keys in `KEPT` and names of registered items, blocks and fluids. **A new device needs
nothing for this. Add a key to `KEPT` only if no player can type its value.** Also dropped: player ids, a teleporter's
other end, big arrays, and what is written on or held in items. Log lines and readouts then lose the same texts,
players' names, addresses, ids, and coordinates over 32 blocks away. A computer isn't saved at all: `writeToNBT` would
stop its machine and write its disks.

What does stay, and the confirmation says so: coordinates, of the machines nearby and of everything on the fluid and
electrical networks they are on, however far those reach; and signal processor programs (`expression`), without their
comments.
