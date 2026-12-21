import FluidSpec.Flux.Impl
/-
Executable `Float` invariant & differential checker for `FluidSpec.Split` and `WaterGasFast ≡ MixFluid` (Lean core only).
Checks:
- `MixFluid.split` invariants: finite outputs, `0 < lam <= 1`, `0 <= x_i <= 1`, `sum x_i = 1`, `0 <= ml_i <= m_i`,
  `0 <= mv_i <= m_i`, `ml_i + mv_i = m_i`, and `shareSum(lam) ≈ 1` (catches F4 unclamped `lam`!).
- `WaterAir.splitValue` & `WaterAirFluid.vapourMass`: `0 <= ml <= mw`, `0 <= mv <= mw`, `pv >= 0`, and `vapourMass(1)`
  never leaks `AIR_CUSHION * V` (catches F5!).
- `WaterGasFast ≡ MixFluid`: state & derivative parity within tight ULP/relative tolerance (catches F11!).
-/
namespace FluidSpec.Split.Impl
open FluidSpec.Flux.Impl

/-- `softCode` with ±37 cut (0-ULP monotone in IEEE-754 double). -/
def softCode (w x : Float) : Float :=
  if w <= 0.0 then (if x > 0.0 then x else 0.0)
  else
    let t := x / w
    if t > softCut then x
    else if t < -softCut then w * Float.exp t
    else if t > 0.0 then x + w * log1p (Float.exp (-t))
    else w * log1p (Float.exp t)

def absF (x : Float) : Float := if x < 0.0 then -x else x

def maxF (a b : Float) : Float := if a < b then b else a

def isFinite (x : Float) : Bool := !x.isNaN && !x.isInf

/-- Check one `MixFluid.split` group vector: arrays `n`, `c`, `x`, `ml`, `mv`, plus scalar `N` and `lam`. -/
def checkGroupSplit (n c x ml mv : Array Float) (N lam : Float) (tol : Float) : Option String := Id.run do
  if !isFinite N || !isFinite lam then
    return some s!"non-finite N={N} or lam={lam}"
  if lam <= 0.0 || lam > 1.0 + tol then
    return some s!"lam out of (0, 1]: lam={lam}"
  if N < -tol then
    return some s!"negative liquid moles N={N}"
  let mut sumX := 0.0
  let mut sumMl := 0.0
  let mut sumN := 0.0
  for i in [:n.size] do
    let ni := n[i]!
    let xi := x[i]!
    let mli := ml[i]!
    let mvi := mv[i]!
    if !isFinite xi || !isFinite mli || !isFinite mvi then
      return some s!"non-finite species[{i}] x={xi} ml={mli} mv={mvi}"
    if xi < -tol || xi > 1.0 + tol then
      return some s!"share[{i}] out of [0,1]: {xi}"
    let mTol := tol * maxF 1.0 (absF ni) + 1e-30
    if ni >= 0.0 then
      if mli < -mTol || mli > ni + mTol then
        return some s!"ml[{i}]={mli} out of [0, {ni}]"
      if mvi < -mTol || mvi > ni + mTol then
        return some s!"mv[{i}]={mvi} out of [0, {ni}]"
    if absF (mli + mvi - ni) > mTol then
      return some s!"ml[{i}]+mv[{i}]={mli + mvi} != n={ni}"
    sumX := sumX + xi
    sumMl := sumMl + mli
    sumN := sumN + (if ni > 0.0 then ni else 0.0)
  if sumN > 0.0 && absF (sumX - 1.0) > tol then
    return some s!"sum(x)={sumX} != 1"
  if sumN > 0.0 && absF (sumMl - N) > tol * maxF 1.0 sumN + 1e-24 then
    return some s!"sum(ml)={sumMl} != N={N}"
  -- Check shareSum(lam) when N < sumN and finite c_i exist
  if sumN > 0.0 && N < sumN * (1.0 - 1e-12) && N > 0.0 then
    let mut sSum := 0.0
    let mut allFin := true
    for i in [:n.size] do
      let ci := c[i]!
      if ci.isInf then allFin := false
      else if n[i]! > 0.0 then
        sSum := sSum + n[i]! / (N + lam * ci)
    if allFin && absF (sSum - 1.0) > maxF tol 1e-4 then
      return some s!"shareSum(lam={lam})={sSum} != 1"
  return none

/-- Check one `WaterAir.splitValue` / `WaterAirFluid` vector: `mw, ma, V, ml, mv, pv, vapAir`. -/
def checkWaterAirSplit (mw ma _V ml mv pv vapAir : Float) (tol : Float) : Option String :=
  if !isFinite ml || !isFinite mv || !isFinite pv || !isFinite vapAir then
    some s!"non-finite ml={ml} mv={mv} pv={pv} vapAir={vapAir}"
  else if mw >= 0.0 && (ml < -tol || mv < -tol || pv < -tol) then
    some s!"negative phase at mw={mw}: ml={ml} mv={mv} pv={pv}"
  else if mw >= 0.0 && absF (ml + mv - mw) > tol * maxF 1.0 mw + 1e-24 then
    some s!"ml+mv={ml + mv} != mw={mw}"
  else if ma >= 0.0 && absF (vapAir - ma) > tol * maxF 1.0 ma + 1e-18 then
    some s!"vapourMass(air)={vapAir} != ma={ma} (air cushion leak)"
  else
    none

/-- Check `WaterGasFast` vs `MixFluid` parity on a pair of state + slope arrays. -/
def checkFastParity (fastVals mixVals : Array Float) (relTol absTol : Float) : Option String := Id.run do
  if fastVals.size != mixVals.size then
    return some s!"length mismatch {fastVals.size} vs {mixVals.size}"
  for i in [:fastVals.size] do
    let f := fastVals[i]!
    let m := mixVals[i]!
    if !isFinite f || !isFinite m then
      return some s!"non-finite entry[{i}]: fast={f} mix={m}"
    let scale := maxF (absF f) (absF m)
    if absF (f - m) > relTol * scale + absTol then
      return some s!"entry[{i}] diverged: fast={f} mix={m} (diff={absF (f - m)})"
  return none

end FluidSpec.Split.Impl
