#!/usr/bin/env python3
"""Compare two rule snapshots (SurfaceRouterLabTest.rules: out/rules-LABEL.csv) and pick routes to draw.

    python3 compare_rules.py OUT_DIR BEFORE AFTER [N]

Prints per room: reachability changes, routes changed, length change, preview p50/p90, click failures; and, for the
reversed cases (id ending ~rev), costs that differ by direction. Writes OUT_DIR/compare-BEFORE-AFTER-routes.csv with the
N most changed routes per room (which: before, after) for render_routes.py.
"""
import csv
import sys


def load(path):
    with open(path) as f:
        return {r["id"]: r for r in csv.DictReader(f)}


def pct(v, q):
    v = sorted(v)
    return v[min(len(v) - 1, max(0, int(round(q * (len(v) - 1)))))] if v else 0


def steps(r):
    return [tuple(int(x) for x in s.split()) for s in r["steps"].split(";") if s]


def main():
    out, a, b = sys.argv[1:4]
    n = int(sys.argv[4]) if len(sys.argv) > 4 else 4
    A, B = load(f"{out}/rules-{a}.csv"), load(f"{out}/rules-{b}.csv")
    picks = []
    for room in ("turbine", "workshop", "synthetic"):
        ids = [i for i in A if A[i]["group"].startswith(room) and i in B]
        fwd = [i for i in ids if not i.endswith("~rev")]
        gained = [i for i in fwd if A[i]["err"] and not B[i]["err"]]
        lost = [i for i in fwd if not A[i]["err"] and B[i]["err"]]
        changed = [i for i in fwd if not A[i]["err"] and not B[i]["err"] and A[i]["steps"] != B[i]["steps"]]
        dl = [int(B[i]["len"]) - int(A[i]["len"]) for i in changed]
        ma = [float(A[i]["ms1500"]) for i in fwd]
        mb = [float(B[i]["ms1500"]) for i in fwd]
        ca = sum(1 for i in fwd if A[i]["click200_err"])
        cb = sum(1 for i in fwd if B[i]["click200_err"])
        print(f"{room}: {len(fwd)} cases; reach gained {len(gained)} {gained[:6]}, lost {len(lost)} {lost[:6]}; changed {len(changed)}"
              + (f" (length {sum(1 for d in dl if d < 0)} shorter, {sum(1 for d in dl if d > 0)} longer, median {pct(dl, .5):+d} voxels)" if dl else "")
              + f"; preview p50/p90 {pct(ma, .5):.1f}/{pct(ma, .9):.0f} -> {pct(mb, .5):.1f}/{pct(mb, .9):.0f} ms; click fails {ca} -> {cb}")
        for lab, S in ((a, A), (b, B)):
            asym = [i for i in fwd if i + "~rev" in S and (S[i]["err"] == "") != (S[i + "~rev"]["err"] == "")]
            casym = [i for i in fwd if i + "~rev" in S and not S[i]["err"] and not S[i + "~rev"]["err"] and S[i]["cost"] != S[i + "~rev"]["cost"]]
            print(f"   {lab}: reach asymmetric {len(asym)}, cost asymmetric {len(casym)} {casym[:5]}")
        if room != "synthetic":
            changed.sort(key=lambda i: abs(int(B[i]["len"]) - int(A[i]["len"])), reverse=True)
            picks += [(i, room) for i in (gained + changed)[:n] if "/" not in i or True]
    with open(f"{out}/compare-{a}-{b}-routes.csv", "w") as f:
        f.write("id,which,i,x,y,z,attach,room\n")
        for i, room in picks:
            for which, S in (("before", A), ("after", B)):
                for k, s in enumerate(steps(S[i])):
                    f.write(f"{i},{which},{k},{s[0]},{s[1]},{s[2]},{s[3]},{room}\n")
    print("picked:", [i for i, _ in picks])


if __name__ == "__main__":
    main()
