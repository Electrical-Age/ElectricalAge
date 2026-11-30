#!/usr/bin/env python3
"""Load a voxel dump written by `/elnlab voxeldump` (format: README.md) into numpy, and answer the cable router's
Space queries from it as DumpSpace does.

    import routelab
    d = routelab.load("dumps/turbine.json")
    d.solid.shape                     # (nx, ny, nz) bool, dump-relative voxels
    d.solid_box(x0, y0, z0, x1, y1, z1)   # world voxels, upper bound exclusive; every voxel solid
    d.blocked_box(...)                # any voxel blocked
    d.block_ids()                     # (nbx, nby, nbz) palette names

Run as a script to replay the dump's checks file (boxes answered by the server) against the bitmaps:
    python3 routelab.py dumps/turbine.json
"""
import csv
import gzip
import json
import os
import sys

import numpy as np


class Dump:
    def __init__(self, header_path):
        with open(header_path) as f:
            self.header = h = json.load(f)
        self.dir = os.path.dirname(os.path.abspath(header_path))
        self.origin = np.array(h["origin_voxels"], dtype=np.int64)   # world voxel of index (0, 0, 0)
        self.dims = tuple(h["dims_voxels"])
        self.dims_blocks = tuple(h["dims_blocks"])
        self.solid = self._bits(h["files"]["solid"])
        self.blocked = self._bits(h["files"]["blocked"])
        # (version 2 dumps: hard and wire voxels; else as blocked)
        self.hard = self._bits(h["files"]["hard"]) if "hard" in h["files"] else self.blocked
        self.wires = self._bits(h["files"]["wires"]) if "wires" in h["files"] else self.blocked

    def _bits(self, name):
        n = int(np.prod(self.dims))
        raw = np.frombuffer(gzip.open(os.path.join(self.dir, name)).read(), dtype=np.uint8)
        return np.unpackbits(raw, bitorder="little")[:n].astype(bool).reshape(self.dims)

    def block_ids(self):
        """Block id names per block, shape dims_blocks."""
        raw = np.frombuffer(gzip.open(os.path.join(self.dir, self.header["files"]["blocks"])).read(), dtype="<u2")
        pal = np.array(self.header["palette"], dtype=object)
        return pal[raw.reshape(self.dims_blocks)]

    def _clip(self, x0, y0, z0, x1, y1, z1):
        lo = np.maximum(np.array([x0, y0, z0]) - self.origin, 0)
        hi = np.minimum(np.array([x1, y1, z1]) - self.origin, self.dims)
        inside = (np.array([x0, y0, z0]) - self.origin >= 0).all() and (np.array([x1, y1, z1]) - self.origin <= self.dims).all()
        return lo, hi, inside

    def solid_box(self, x0, y0, z0, x1, y1, z1):
        """Space.solid: every voxel of the box (world voxels, exclusive upper) solid; false if it reaches outside."""
        lo, hi, inside = self._clip(x0, y0, z0, x1, y1, z1)
        if not inside or (hi <= lo).any():
            return False
        return bool(self.solid[lo[0]:hi[0], lo[1]:hi[1], lo[2]:hi[2]].all())

    def blocked_box(self, x0, y0, z0, x1, y1, z1):
        """Space.blocked: any voxel of the box blocked; outside the dump is air."""
        lo, hi, _ = self._clip(x0, y0, z0, x1, y1, z1)
        if (hi <= lo).any():
            return False
        return bool(self.blocked[lo[0]:hi[0], lo[1]:hi[1], lo[2]:hi[2]].any())

    def world(self, idx):
        """Dump-relative voxel index -> world voxel."""
        return np.asarray(idx) + self.origin


def load(header_path):
    return Dump(header_path)


def check(header_path):
    d = load(header_path)
    path = os.path.join(d.dir, d.header["files"]["checks"])
    n = bad = 0
    with open(path) as f:
        for row in csv.DictReader(f):
            box = [int(row[k]) for k in ("x0", "y0", "z0", "x1", "y1", "z1")]
            n += 1
            if d.solid_box(*box) != (row["solid"] == "1") or d.blocked_box(*box) != (row["blocked"] == "1"):
                bad += 1
                if bad <= 5:
                    print("mismatch", box, row)
    print(f"{header_path}: {n} boxes, {bad} differ from the server's snapshot Space; "
          f"solid {d.solid.mean():.3f}, blocked {d.blocked.mean():.3f} of {d.solid.size} voxels")
    return bad


if __name__ == "__main__":
    sys.exit(1 if sum(check(p) for p in sys.argv[1:]) else 0)
