/-
Executable `Float` spec for `FluidSpec.Flux` (Lean core only, no Mathlib).
Mirrors the mathematically clean target formulas for `Network.java` with the `±37` softplus cut (0 ULP jump in
IEEE-754 double), cancellation-free `streams` (`0 < x <= 37` via `qm = g * S * log1p(exp(-x))`), `window` with
`min(f, 1 - B)`, `pumpWork` dividing by `rhoGas` for gas pumps (NOT `gasDraw`), and `turbineWork` using `drawOf`.
-/
namespace FluidSpec.Flux.Impl

/-- Softplus cut at ±37: `e^-37 ≈ 8.53e-17 < 0.5 ulp(1)` so both cuts are 0-ULP continuous in IEEE-754 double. -/
def softCut : Float := 37.0

/-- Stable `log(1 + u)` for `u >= 0` (uses `Float.log (1 + u)` when `u >= 1e-6`, Taylor series below so `log1p(1e-16)` is exact). -/
def log1p (u : Float) : Float :=
  if u < 1e-4 then
    u * (1.0 - u * (0.5 - u * (1.0 / 3.0 - u * 0.25)))
  else
    Float.log (1.0 + u)

/-- `Network.spc` with ±37 cut. -/
def spc (x : Float) : Float :=
  if x > softCut then x
  else if x < -softCut then Float.exp x
  else if x > 0.0 then x + log1p (Float.exp (-x))
  else log1p (Float.exp x)

/-- `Network.sgc` with ±37 cut (both upper and lower). -/
def sgc (x : Float) : Float :=
  if x > softCut then 1.0
  else if x < -softCut then Float.exp x
  else 1.0 / (1.0 + Float.exp (-x))

/-- `Network.streams` for a plain pipe: cancellation-free for `x > 0` so `q-` is never negative in IEEE-754 double. -/
def streams (g S dp : Float) : Float × Float :=
  if S <= 0.0 then
    if dp >= 0.0 then (g * dp, 0.0) else (0.0, -g * dp)
  else
    let x := dp / S
    if x > softCut then
      (g * dp, 0.0)
    else if x > 0.0 then
      let qm := g * S * log1p (Float.exp (-x))
      (g * dp + qm, qm)
    else if x < -softCut then
      let qp := g * S * Float.exp x
      (qp, qp - g * dp)
    else
      let qp := g * S * log1p (Float.exp x)
      (qp, qp - g * dp)

def crack : Float := 1.0

def checkSp (x : Float) : Float :=
  if x <= 0.0 then 0.0
  else
    let s0 := log1p (Float.exp (-crack))
    let g0 := 1.0 / (1.0 + Float.exp crack)
    (spc (x - crack) - s0 - g0 * x) / (1.0 - g0)

def checkSg (x : Float) : Float :=
  if x <= 0.0 then 0.0
  else
    let g0 := 1.0 / (1.0 + Float.exp crack)
    (sgc (x - crack) - g0) / (1.0 - g0)

def checkGate (x : Float) : Float :=
  let s := checkSg x
  s * s

def checkRoot (x : Float) : Float :=
  let f := checkSp x
  f * f / (f + 1.0)

def pumpFlow (speed qMax h0 w S drive : Float) : Float :=
  if speed <= 0.0 || qMax <= 0.0 || h0 <= 0.0 || S <= 0.0 then 0.0
  else speed * qMax * Float.sqrt (w * spc ((1.0 + drive / h0) / w)) * checkGate ((h0 + drive) / S)

/--
Target `Network.pumpWork` spec (F3):
For a gas pump, `q = rhoGas * (1 - liquidWindow) * pumpFlow(...)` and `W = q * P / (rhoGas * eta)` (NOT dividing by
`gasDraw = rhoGas * (1 - liquidWindow)`!), so work goes smoothly to `0` as `liquidWindow -> 1`.
Here `rhoFluid` is `rhoGas` for a gas pump and `rhoDraw` for a liquid pump, and `qMass` is the actual mass flow `qs[0]`.
Not covered: an anyPhase pump on gas (the adiabatic work of compression in place of `P`; PumpTest checks it).
-/
def pumpWork (qMass rhoFluid eta S drive : Float) : Float :=
  if qMass <= 0.0 || rhoFluid <= 0.0 || eta <= 0.0 then 0.0
  else
    let P := S * spc (-drive / S)
    qMass * P / (rhoFluid * eta)

def regDrive (relief : Bool) (set W pa pb : Float) : Float :=
  if relief then pa - (set + W * spc ((pb - set) / W))
  else set - W * spc ((set - pa) / W) - pb

def regulatorFlow (g S : Float) (relief : Bool) (set W pa pb : Float) : Float :=
  if g <= 0.0 || set <= 0.0 || S <= 0.0 || W <= 0.0 then 0.0
  else g * S * checkSp (regDrive relief set W pa pb / S)

def turbineFlow (c rho S pa pb : Float) : Float :=
  if c <= 0.0 || rho <= 0.0 || pa <= 0.0 || S <= 0.0 then 0.0
  else
    let sp := S * checkRoot ((pa - pb) / S)
    let T := (pa + pb) * sp / pa
    if T <= 0.0 then 0.0 else c * Float.sqrt (rho * T)

/-- Target `Network.turbineWork` spec (F8): `eta * drop * q * xw` where `xw` comes from `drawOf(e)[0]`. -/
def turbineWork (eta drop q xw : Float) : Float :=
  if q <= 0.0 || drop <= 0.0 || eta <= 0.0 then 0.0 else eta * drop * q * xw

def flowSigma (x : Float) : Float :=
  if !(x > 0.0) then 0.0
  else if x <= 1.0 then
    let b := 1.0 + x * x * x * x
    x / Float.pow b 0.25
  else
    let u := 1.0 / (x * x * x * x)
    Float.pow (1.0 + u) (-0.25)

def smoothStep (x : Float) : Float :=
  if x <= -1.0 then 0.0
  else if x >= 1.0 then 1.0
  else
    let t := 0.5 * (x + 1.0)
    t * t * (3.0 - 2.0 * t)

/-- Fixed `Flux.window`: uses `min(f, 1 - B)` so a full node (`top = 1`) has `window = 1` at every port `f <= 1`. -/
def window (B f top : Float) : Float :=
  let fc := if f < 1.0 - B then f else 1.0 - B
  smoothStep ((top - fc) * (2.0 / B) - 1.0)

end FluidSpec.Flux.Impl
