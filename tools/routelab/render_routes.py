#!/usr/bin/env python3
"""Draw routes over a voxel dump: a top view (the highest solid voxel per column inside the routes' box, as grey
levels) and a side view (solid voxels seen through the routes' box), each route as a coloured line.

    python3 render_routes.py DUMP.json ROUTES.csv OUT_DIR [ID ...]

ROUTES.csv: id,which,i,x,y,z,attach (world voxels; Router2Test's router2-flat-routes.csv). Needs numpy, matplotlib.
"""
import csv
import os
import sys
from collections import defaultdict

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import routelab  # noqa: E402

COLOURS = {"today": "#d62728", "flat": "#1f77b4", "before": "#d62728", "after": "#1f77b4"}


def main():
    dump, routes_csv, out = sys.argv[1:4]
    want = set(sys.argv[4:])
    room = os.path.basename(dump).split(".")[0]
    d = routelab.load(dump)
    routes = defaultdict(lambda: defaultdict(list))
    with open(routes_csv) as f:
        for r in csv.DictReader(f):
            if want and r["id"] not in want:
                continue
            if room and r.get("room", room) != room:
                continue
            routes[r["id"]][r["which"]].append((int(r["x"]), int(r["y"]), int(r["z"])))
    os.makedirs(out, exist_ok=True)
    for rid, by in routes.items():
        pts = np.array([p for v in by.values() for p in v])
        lo = pts.min(axis=0) - 48
        hi = pts.max(axis=0) + 48
        # (vertically: from a block under the lowest point to just over the highest, so roofs don't hide the floor)
        lo[1] = pts[:, 1].min() - 16
        hi[1] = pts[:, 1].max() + 4
        o = d.origin
        lo = np.maximum(lo, o)
        hi = np.minimum(hi, o + np.array(d.dims))
        sl = d.solid[lo[0] - o[0]:hi[0] - o[0], lo[1] - o[1]:hi[1] - o[1], lo[2] - o[2]:hi[2] - o[2]]
        fig, ax = plt.subplots(1, 2, figsize=(13, 6))
        # top view: height of the highest solid voxel (x, z), within the box
        ys = np.arange(lo[1], hi[1])
        top = np.where(sl.any(axis=1), ys[np.clip(sl.shape[1] - 1 - np.argmax(sl[:, ::-1, :], axis=1), 0, sl.shape[1] - 1)], np.nan)
        ax[0].imshow(top.T, origin="lower", cmap="Greys", extent=(lo[0], hi[0], lo[2], hi[2]), interpolation="nearest")
        # side view: solid seen through z (x, y)
        side = sl.mean(axis=2)
        ax[1].imshow(side.T, origin="lower", cmap="Greys", extent=(lo[0], hi[0], lo[1], hi[1]), interpolation="nearest", vmin=0, vmax=1)
        for which, p in by.items():
            p = np.array(p)
            ax[0].plot(p[:, 0], p[:, 2], "-", color=COLOURS.get(which, "k"), lw=2, label=which)
            ax[1].plot(p[:, 0], p[:, 1], "-", color=COLOURS.get(which, "k"), lw=2, label=which)
            ax[0].plot(p[0, 0], p[0, 2], "o", color="k")
            ax[0].plot(p[-1, 0], p[-1, 2], "s", color="k")
        ax[0].set_title(f"{rid}: top view (darker: higher solid, up to just over the route)")
        ax[0].set_xlabel("x (voxels)")
        ax[0].set_ylabel("z (voxels)")
        ax[1].set_title("side view (grey: share of solid voxels through z)")
        ax[1].set_xlabel("x (voxels)")
        ax[1].set_ylabel("y (voxels)")
        ax[0].legend(loc="upper right")
        fig.tight_layout()
        name = rid.replace("/", "_").replace("~", "_")
        fig.savefig(os.path.join(out, f"{name}.png"), dpi=90)
        plt.close(fig)
        print("wrote", os.path.join(out, f"{name}.png"))


if __name__ == "__main__":
    main()
