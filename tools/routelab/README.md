# Route lab

Tools for studying the cable router (`node/voxel/Router`) on real rooms without a Minecraft server.

## Dumping a room

On a server running this jar (op): `/elnlab voxeldump X0 Y0 Z0 X1 Y1 Z1 NAME` (block coordinates, inclusive; at most
120000 blocks). It loads the chunks, takes a `RouteView.snapshot` of the box (as the route preview does) and writes
under `<world>/eln-dumps/`:

| File | Content |
|---|---|
| `NAME.json` | header: origin and size, encoding, block palette, source world, commit (`BuildInfo.COMMIT`), game time, check results, query timings |
| `NAME.solid.bin.gz` | one bit per voxel: `CablePlacer.space(view).solid` of that voxel (a cable may lie against it) |
| `NAME.blocked.bin.gz` | one bit per voxel: `.blocked` of that voxel (in a route's way) |
| `NAME.hard.bin.gz` | (version 2) one bit per voxel: `.hard` (in the way and no voxel block's part: what an air run keeps its clearance from) |
| `NAME.wires.bin.gz` | (version 2) one bit per voxel: `.wires` (a cable touching it would be wired: cables, pin contacts) |
| `NAME.blocks.bin.gz` | uint16 little-endian palette index per block |
| `NAME.checks.csv` | 4000 random boxes and the server's answers (snapshot `solid`, `blocked`; live level `live_solid`, `live_blocked`) |

Voxel bitmaps: shape `(nx, ny, nz)` = `dims_voxels`, voxel `(x, y, z)` relative to `origin_voxels` (world voxels =
block * 16) at bit `i = (x*ny + y)*nz + z`, byte `i >> 3`, bit `i & 7` from the least significant (`numpy.unpackbits(...,
bitorder="little")`), gzipped. Blocks: shape `dims_blocks`, index `(bx*nby + by)*nbz + bz`.

The router asks the world only `solid(box)` and `blocked(box)` (world voxels, upper bound exclusive). Both are per
voxel: `solid(box)` is true iff every voxel of the box is solid, `blocked(box)` iff any voxel is blocked (read off
`CablePlacer.solid` and `RouteView.obstacles`; the command checks 40000 boxes against the snapshot and the live level,
`check` in the header, and the two rooms dumped on 2026-11-30 matched exactly). Outside a dump the lab answers air with
no support (blocked false, solid false). The router never looks there for ends inside the dump's room if the dump
reaches 7 blocks past it on every axis: a leg's search box is its ends' box plus `CableRouter.MARGIN` (96 voxels, 6
blocks) on each axis, and its queries reach a few voxels past that. `DumpSpace.outside` counts queries that did
reach out; the benchmark reports it.

## Java

`mods.eln.node.voxel.DumpSpace.load(Path.of("NAME.json"))` is a `CableRouter.Space`. `RouteLab` has the rest:
`run` (a timed `CableRouter.route` with each pass's expansions via `Router.Trace`, and a counted rerun),
`trace` (every expanded node to CSV), `attachable`, `room`, `ends`, `pairs` (seeded route ends).

`RouteLabTest` runs on dumps when `ROUTELAB_DIR` points at a directory holding them, a `rooms.csv`
(`name,x0,y0,z0,x1,y1,z1,sx,sy,sz`: the box route ends are drawn from, blocks inclusive, and a block inside it) and
optionally a `traces.csv` (`room,` then a pair line as below). Output goes to `ROUTELAB_DIR/out`:

    ROUTELAB_DIR=/path/to/dumps ./gradlew :test --tests '*RouteLabTest*'

- `NAME.pairs.csv`: `id,ax,ay,az,a_attach,a_dir,bx,by,bz,b_attach,b_dir` (world voxels; attach and dir as
  `Direction` 3D values: 0 down, 1 up, 2 north, 3 south, 4 west, 5 east; attach is the face the cable lies against, 0 a
  floor; dir -1 a free point). Kept once written, so reruns time the same pairs.
- `bench.csv`, `bench-summary.txt`: per pair and budget (1500 ms preview, 200 ms click) the median of three runs; columns
  in `RouteLab.Run.HEADER` (`sup_*`: the supports-only pass, `air_*`: the pass with the air allowance; `exp` counts
  nodes popped including stale ones; `space_calls`/`space_ms` from a separate run through a counting Space).
- `air-gain.csv`: each pair routed on supports only and with the air allowance, 10 s each (length, steps, error).
- `bench.jfr`: a JFR recording of the benchmark at 1500 ms (`jfr view hot-methods bench.jfr`).
- `NAME.chains.csv`, `preview-offline.csv`, `preview-offline-summary.txt`: the routes a kit preview asks for (each pair with
  0, 2 and 5 waypoints, device ends, a pin over the floor) and the worker's share of each on the dump (route, outline boxes).
- `sweeps.csv`: camera turns replayed through a worker run as KitPreview's (one thread, newest aim wins, a running route
  not stopped): how long after the last aim its outline came, and how stale the outline was during the turn.
- `trace-ID.nodes.csv`: `pass,search,order,x,y,z,attach,dir,air,g,h,f` for every node expanded, a `# search` line after
  each search with its totals; `trace-ID.route.csv`: the route's steps.

`/elnlab routebench NAME` routes `<world>/eln-dumps/NAME.pairs.csv` in the running world (live level at 200 ms on the
server thread, as a click; a preview snapshot at 1500 and 200 ms off it) into `NAME.bench-live.csv`.
`/elnlab previewbench NAME` times KitPreview's stages for `NAME.chains.csv` (the aim's end, the snapshot, the route, the
outline boxes) into `NAME.preview-live.csv`, and snapshots by size into `NAME.snapshot-size.csv`.

## Router2 (router study step 5)

`Router2` (test sources) is a prototype of the surface router with air runs as edges, a primitive core and one pass;
`Router2Test` compares it with the router uncapped (`Router.surfaceLimit` raised) on the benchmark pairs, device and
pin chains, named traces and synthetic air-only scenes (needs `-PtestHeap=8g` or so): `router2-gates.csv` (costs,
reachability, timings at 200 and 1500 ms, Space queries per expansion), `router2-reverse.csv` (each case both ways round),
`router2-flat.csv` and `router2-flat-routes.csv` (a flat air price of +1 per lattice step against today's).
`render_routes.py DUMP.json router2-flat-routes.csv OUT [ID ...]` draws routes as PNGs (top and side views).

## Python

    nix-shell -p 'python3.withPackages(p: [p.numpy])'
    python3 tools/routelab/routelab.py dumps/NAME.json     # replays NAME.checks.csv against the bitmaps

    import routelab
    d = routelab.load("dumps/NAME.json")
    d.solid, d.blocked          # bool arrays (nx, ny, nz)
    d.solid_box(x0, y0, z0, x1, y1, z1), d.blocked_box(...)   # the Space queries, world voxels
    d.block_ids()               # block names per block
