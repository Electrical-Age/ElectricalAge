/-
Executable forward-mode dual-number arithmetic (Lean core only — no Mathlib, compiled into `speccheck`).
Matches `mods.eln.fluidcore.D` with the tightened `±37` cut in `D.softplus`, width projection
(`nGrad ∈ {0, 2, S+2}`), and 1-arg / 2-arg `D.lift`.
-/
namespace FluidSpec.AD.Impl

structure Dual where
  v : Float
  g : Array Float

def dConst (v : Float) (n : Nat) : Dual :=
  ⟨v, Array.replicate n 0.0⟩

def dIn (v : Float) (idx n : Nat) : Dual :=
  let g := (Array.replicate n 0.0).set! idx 1.0
  ⟨v, g⟩

def dAdd (a b : Dual) : Dual :=
  ⟨a.v + b.v, (Array.range a.g.size).map fun i => a.g[i]! + b.g[i]!⟩

def dSub (a b : Dual) : Dual :=
  ⟨a.v - b.v, (Array.range a.g.size).map fun i => a.g[i]! - b.g[i]!⟩

def dMul (a b : Dual) : Dual :=
  ⟨a.v * b.v, (Array.range a.g.size).map fun i => a.g[i]! * b.v + a.v * b.g[i]!⟩

def dDiv (a b : Dual) : Dual :=
  let q := a.v / b.v
  ⟨q, (Array.range a.g.size).map fun i => (a.g[i]! - q * b.g[i]!) / b.v⟩

def dAddC (a : Dual) (c : Float) : Dual :=
  ⟨a.v + c, a.g⟩

def dMulC (a : Dual) (c : Float) : Dual :=
  ⟨a.v * c, a.g.map (· * c)⟩

def dMap (a : Dual) (f d : Float) : Dual :=
  ⟨f, a.g.map (· * d)⟩

def dExp (a : Dual) : Dual :=
  let e := Float.exp a.v
  dMap a e e

def dLog (a : Dual) : Dual :=
  dMap a (Float.log a.v) (1.0 / a.v)

def dLin (a : Dual) (b : Float) (x : Dual) : Dual :=
  ⟨a.v + b * x.v, (Array.range a.g.size).map fun i => a.g[i]! + b * x.g[i]!⟩

/-- Stable `log(1 + u)` for `u >= 0`: Taylor series below `1e-4` (error < 2.5e-17) so `log1p(exp(-30.5))`
    keeps full 53-bit precision matching Java's `Math.log1p`. -/
def log1pF (u : Float) : Float :=
  if u < 1e-4 then
    u * (1.0 - u * (0.5 - u / 3.0))
  else
    Float.log (1.0 + u)

/-- Tightened `±37` `D.softplus(x, w) = w * softplus(x / w)` matching IEEE-754 double precision
    (`e^-37 ≈ 8.5e-17 < 0.5 ulp(1)` — eliminates the `~5.7e-14` jump at `±30`). -/
def dSoftplus (x w : Dual) : Dual :=
  let t := x.v / w.v
  let sp :=
    if t > 37.0 then t
    else if t < -37.0 then Float.exp t
    else if t > 0.0 then t + log1pF (Float.exp (-t))
    else log1pF (Float.exp t)
  let sig :=
    if t > 37.0 then 1.0
    else if t < -37.0 then Float.exp t
    else 1.0 / (1.0 + Float.exp (-t))
  let dw := sp - t * sig
  ⟨w.v * sp, (Array.range x.g.size).map fun i => sig * x.g[i]! + dw * w.g[i]!⟩

def dLift1 (x : Dual) (f : Dual → Dual) : Dual :=
  let r := f (dIn x.v 0 1)
  let dx := r.g[0]!
  ⟨r.v, x.g.map (dx * ·)⟩

def dLift2 (x y : Dual) (f : Dual → Dual → Dual) : Dual :=
  let r := f (dIn x.v 0 2) (dIn y.v 1 2)
  let dx := r.g[0]!
  let dy := r.g[1]!
  ⟨r.v, (Array.range x.g.size).map fun i => dx * x.g[i]! + dy * y.g[i]!⟩

/-- Prefix projection to width `k ≤ n` (`k = 0`: scalar value-only; `k = 2`: `(T, Vg)` inner Newton). -/
def dProject (k : Nat) (d : Dual) : Dual :=
  ⟨d.v, (Array.range k).map fun i => d.g[i]!⟩

/-- Sample 1-arg thermo expression (`vLiquid`: `v0 * exp(-(p - p0)/K)`). -/
def thermoVLiq (p : Dual) : Dual :=
  dMulC (dExp (dMulC (dAddC p (-101325.0)) (-1.0 / 2.2e9))) 1.043e-3

/-- Sample 2-arg thermo expression (`uVapour`-like: `cp * (T - T0) - R * T - T * pv * 1e-6`). -/
def thermoUVap (t pv : Dual) : Dual :=
  dSub (dSub (dMulC (dAddC t (-293.15)) 1860.0) (dMulC t 461.5)) (dMulC (dMul t pv) 1e-6)

end FluidSpec.AD.Impl
